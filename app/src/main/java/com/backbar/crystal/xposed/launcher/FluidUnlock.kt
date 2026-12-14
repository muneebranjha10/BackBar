package com.backbar.crystal.xposed.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * FluidMotion's launcher callback strategy, ported to modern libxposed.
 * Only native launcher unlock callbacks trigger this visual effect. Never
 * dismiss keyguard, alter credentials, inject touches or suppress OEM callbacks.
 */
internal object FluidUnlock {
    private const val TAG = "FluidUnlock"
    private const val STUB = "com.android.systemui.shared.system.smartspace.ILauncherUnlockAnimationController\$Stub"
    private const val CELL = "com.honeyspace.ui.common.CellLayout"
    private val main = Handler(Looper.getMainLooper())
    private val hooked = ConcurrentHashMap.newKeySet<Method>()
    private val items = ArrayList<Item>()
    private var animator: ValueAnimator? = null
    private var lastStart = 0L
    private var runningRoot: View? = null
    private val matrix = Matrix()
    private data class Item(val view: View, val anchorX: Float, val anchorY: Float,
        val delay: Long, val alpha: Float)
    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
        ModulePrefs.boolean(PrefKeys.FLUID_UNLOCK, false)

    fun install() {
        val stub = HookEnv.findClass(STUB) ?: run {
            HookEnv.log("$TAG: launcher unlock binder stub not found; native animation retained")
            return
        }
        var count = 0
        for (ctor in stub.declaredConstructors) {
            if (ctor.intercept { chain ->
                val result = chain.proceed()
                val type = chain.thisObject?.javaClass
                if (type != null) Guard.run("$TAG.discovery", Unit) { hookController(type, stub) }
                result
            } != null) count++
        }
        ModulePrefs.addListener { if (!enabled()) main.post { finish() } }
        HookEnv.log("$TAG: installed $count native unlock-controller constructor hooks")
    }

    private fun hookController(type: Class<*>, stub: Class<*>) {
        var owner: Class<*>? = type
        while (owner != null && owner != stub) {
            for (method in owner.declaredMethods) {
                val args = method.parameterTypes
                // Signature identified in the reference APK: (View, long, long).
                if (args.size != 3 || !View::class.java.isAssignableFrom(args[0]) ||
                    args[1] != Long::class.javaPrimitiveType || args[2] != Long::class.javaPrimitiveType ||
                    java.lang.reflect.Modifier.isStatic(method.modifiers) ||
                    !hooked.add(method)) continue
                val handle = method.intercept { chain ->
                    val root = chain.args.firstOrNull() as? View
                    val delay = (chain.args.getOrNull(2) as? Long ?: 0L).coerceIn(0L, 1000L)
                    // Reference FluidMotion hooks BEFORE the native callback.
                    // Keep the original callback and its return value intact.
                    if (root != null && enabled()) {
                        HookEnv.log("$TAG: native callback fired")
                        val launch = Runnable {
                            Guard.run("$TAG.callback", Unit) { schedule(root, delay) }
                        }
                        if (Looper.myLooper() == Looper.getMainLooper()) launch.run()
                        else main.post(launch)
                    }
                    chain.proceed()
                }
                if (handle == null) hooked.remove(method)
                else HookEnv.log("$TAG: callback matched ${method.declaringClass.name}.${method.name}")
            }
            owner = owner.superclass
        }
    }

    private fun schedule(root: View, delay: Long) {
        val now = SystemClock.uptimeMillis()
        if (now - lastStart < 300L && runningRoot === root) return
        lastStart = now
        if (!enabled() || !root.isAttachedToWindow || root.display?.displayId != 0) return
        finish()
        runningRoot = root
        // Callback root can be a child of the workspace. Its root window may
        // contain other panels, so collect only recognized workspace cells.
        val cell = HookEnv.findClass(CELL)
        if (cell == null) {
            HookEnv.log("$TAG: CellLayout not found; native animation retained")
            runningRoot = null
            return
        }
        val targets = ArrayList<View>()
        collect(root, cell, targets)
        if (targets.isEmpty() && root.rootView !== root) collect(root.rootView, cell, targets)
        if (targets.isEmpty()) {
            HookEnv.log("$TAG: no visible workspace icons under callback root or window")
            runningRoot = null
            return
        }
        val rootXY = IntArray(2)
        val xy = IntArray(2)
        root.getLocationOnScreen(rootXY)
        val centerX = rootXY[0] + root.width / 2f
        val centerY = rootXY[1] + root.height / 2f
        val centers = targets.map { v ->
            v.getLocationOnScreen(xy)
            v to (xy[1] + v.height / 2f)
        }.sortedBy { it.second }
        val minY = centers.first().second
        val pitch = targets.map { it.height }.sorted().let { it[it.size / 2] }.coerceAtLeast(1)
        for ((v, cy) in centers) {
            v.getLocationOnScreen(xy)
            val row = ((cy - minY) / pitch).roundToInt()
            val column = abs(xy[0] + v.width / 2f - centerX) /
                (root.width / 2f).coerceAtLeast(1f)
            // Preserve ordinary view alpha, scale, translations and pivots.
            items += Item(v, centerX - xy[0], centerY - xy[1],
                FluidUnlockMotion.delay(row, column), v.transitionAlpha)
        }
        root.addOnAttachStateChangeListener(detachListener)
        val duration = FluidUnlockMotion.FLY_MS + FluidUnlockMotion.SETTLE_MS +
            (items.maxOfOrNull { it.delay } ?: 0L)
        val a = ValueAnimator.ofFloat(0f, duration.toFloat()).apply {
            this.duration = duration
            startDelay = delay
            interpolator = LinearInterpolator()
        }
        animator = a
        try {
            frame(0L)
            a.addUpdateListener {
                if (animator !== a) return@addUpdateListener
                if (!enabled() || !root.isAttachedToWindow) {
                    finish()
                    return@addUpdateListener
                }
                Guard.run("$TAG.frame", Unit) { frame((it.animatedValue as Float).toLong()) }
            }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator === a) finish()
                }
            })
            a.start()
            HookEnv.log("$TAG: native unlock fly-in started, icons=${items.size}, delay=$delay")
        } catch (t: Throwable) {
            finish()
            HookEnv.log("$TAG: animation failed; restored stock views", t)
        }
    }

    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { if (runningRoot === v) finish() }
    }

    private fun collect(v: View, cell: Class<*>, output: MutableList<View>) {
        if (!v.isShown || v.width <= 0 || v.height <= 0 || output.size >= 96) return
        if (v is ViewGroup && cell.isInstance(v)) {
            // Only children in the recognized workspace cell; don't animate
            // arbitrary launcher windows, wallpaper or search surfaces.
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i)
                if (child.isShown && child.width > 0 && child.height > 0 &&
                    child.getGlobalVisibleRect(Rect()) && output.size < 96) output.add(child)
            }
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), cell, output)
    }

    private fun frame(time: Long) {
        for (item in items) {
            val p = FluidUnlockMotion.progress(time - item.delay)
            val scale = FluidUnlockMotion.scale(p)
            matrix.setScale(scale, scale, item.anchorX, item.anchorY)
            item.view.setAnimationMatrix(matrix)
            item.view.transitionAlpha = item.alpha * FluidUnlockMotion.alpha(p)
        }
    }

    private fun finish() {
        val a = animator
        animator = null
        a?.removeAllUpdateListeners()
        a?.removeAllListeners()
        a?.cancel()
        runningRoot?.removeOnAttachStateChangeListener(detachListener)
        runningRoot = null
        for (item in items) {
            runCatching {
                item.view.setAnimationMatrix(null)
                item.view.transitionAlpha = item.alpha
            }
        }
        items.clear()
    }
}
