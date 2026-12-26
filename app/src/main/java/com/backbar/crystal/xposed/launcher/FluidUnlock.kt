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
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * FluidMotion's launcher callback strategy, ported to modern libxposed.
 * Native unlock and the unlocked Home clock-cover reveal share this renderer. Never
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
    private var workspace: UnlockWorkspace? = null
    private val timeout = Runnable { if (workspace != null) finish() }
    private var lastStart = 0L
    private var runningRoot: WeakReference<View>? = null
    private val matrix = Matrix()
    private var coverReveal = false
    private var coverTime = 0L
    private fun coverEnabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)
    private var centerReveal = false
    private fun centerEnabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.GLASS_CENTER,false)
    private fun sessionEnabled() = when {
        centerReveal -> centerEnabled()
        coverReveal -> coverEnabled()
        else -> enabled()
    }
    private data class Item(val view: WeakReference<View>, val anchorX: Float, val anchorY: Float,
        val delay: Long, val dock: Boolean)
    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
        ModulePrefs.boolean(PrefKeys.FLUID_UNLOCK, false)

    fun install() {
        ModulePrefs.addListener { main.post { if (!sessionEnabled()) finish() } }
        val stub = HookEnv.findClass(STUB) ?: run {
            HookEnv.log("$TAG: no controller stub, waiting for unlocked Home")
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
                            Guard.run("$TAG.callback", Unit) {
                                val window = root.rootView
                                if (window.isAttachedToWindow && window.width > 0) schedule(window, delay)
                                else window.post { Guard.run("$TAG.layout", Unit) { schedule(window.rootView, delay) } }
                            }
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

    /** Some One UI versions have no matching controller method. This event
     * comes from the already-unlocked, focused launcher. Never play twice. */
    fun onHomeUnlocked(root: View) {
        if (!enabled() || !root.hasWindowFocus() || !root.isShown ||
            animator != null || SystemClock.uptimeMillis() - lastStart < 1500L) return
        Guard.run("$TAG.home", Unit) { schedule(root, 0L) }
    }

    // A user dismissal is a distinct event every time, independent of the
    // native unlock callback debounce and the biometric animation preference.
    fun onCenterDismissed(root: View) {
        if (!centerEnabled() || !root.hasWindowFocus() || !root.isShown) return
        Guard.run("$TAG.center", Unit) { schedule(root,0L,fromCenter = true) }
    }

    private fun schedule(root: View, delay: Long, fromCenter: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (coverReveal || (!fromCenter && runningRoot?.get() === root && (animator != null || now-lastStart < 300L))) return
        val allowed = if (fromCenter) centerEnabled() else enabled()
        if (!allowed || !ValueAnimator.areAnimatorsEnabled() || !root.isAttachedToWindow ||
            root.display?.displayId != 0) return
        finish()
        val grid = UnlockWorkspace(root, HookEnv.findClass(CELL))
        if (!runCatching { grid.prepare() }.getOrDefault(false)) {
            grid.restore()
            HookEnv.log("$TAG: no visible home tiles, keeping stock animation")
            return
        }
        centerReveal = fromCenter
        workspace = grid
        runningRoot = WeakReference(root)
        root.addOnAttachStateChangeListener(detachListener)
        lastStart = now
        animateFrom(0L, delay, grid)
    }

    /** This entry is only for a real, unlocked launcher-owned cover.
     * It does not require a biometric event or the separate native-unlock toggle.
     */
    fun beginCoverReveal(root: View): Boolean {
        if (coverReveal && runningRoot?.get() === root) return true
        if (!coverEnabled() || !prepare(root,true)) return false
        coverTime = 0L
        // No frame-zero flash: the first pose is set by the gesture
        // before the same traversal draws the moving glass.
        HookEnv.log("$TAG: clock cover reveal prepared, icons=${items.size}")
        return true
    }

    // Opening the cover uses the exact same icon/dock renderer in reverse.
    // Start with settled icons, not frame zero, to avoid a visible jump.
    fun beginCoverHide(root: View): Boolean {
        if (!coverEnabled() || !prepare(root,true)) return false
        coverTime = coverDuration()
        updateCoverPose(0f)
        return true
    }

    private fun coverDuration(): Long = FluidUnlockMotion.FLY_MS + FluidUnlockMotion.SETTLE_MS +
        (items.maxOfOrNull { it.delay } ?: 0L)

    /** Home cover keeps icons readable at their native size. Both directions
     * use the same reversible wallpaper phase, not the unlock timeline. */
    fun updateCoverPose(wallpaperAlpha:Float) {
        if(!coverReveal)return
        for(item in items) {
            val view = item.view.get() ?: continue
            if(item.dock) matrix.setTranslate(0f,view.height*CoverSheetMotion.dockOffset(wallpaperAlpha))
            else {
                val scale=CoverSheetMotion.iconScale(wallpaperAlpha)
                matrix.setScale(scale,scale,item.anchorX,item.anchorY)
            }
            view.setAnimationMatrix(matrix)
        }
    }

    fun updateCoverHide(wallpaperAlpha: Float) {
        if (!coverReveal) return
        coverTime = CoverSheetMotion.hideTime(wallpaperAlpha,coverDuration())
        frame(coverTime)
    }

    fun updateCoverReveal(coveredFraction: Float) {
        if (!coverReveal) return
        coverTime = CoverSheetMotion.revealTime(coveredFraction)
        frame(coverTime)
    }

    fun completeCoverReveal() {
        if (coverReveal) animateFrom(coverTime,0L)
    }

    fun cancelCoverReveal() {
        if (coverReveal) finish()
    }

    private fun prepare(root: View, forCover: Boolean): Boolean {
        if (!root.isAttachedToWindow || root.display?.displayId != 0) return false
        finish()
        runningRoot = WeakReference(root)
        coverReveal = forCover
        val cell = HookEnv.findClass(CELL)
        // Dock, page indicators and visible CellLayout subclasses can still
        // be animated on builds which moved the original CellLayout class.
        val targets = ArrayList<View>()
        val dock = LinkedHashSet<View>()
        findDock(root, root, dock)
        collect(root, cell, targets, dock)
        targets.addAll(dock.filterNot { it in targets })
        if (targets.isEmpty()) {
            HookEnv.log("$TAG: no visible workspace icons under callback root or window")
            finish()
            return false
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
            items += Item(WeakReference(v), centerX - xy[0], centerY - xy[1],
                if (v in dock) 0L else FluidUnlockMotion.delay(row, column), v in dock)
        }
        root.addOnAttachStateChangeListener(detachListener)
        return true
    }

    private fun animateFrom(from: Long, delay: Long, grid: UnlockWorkspace? = null) {
        val root = runningRoot?.get() ?: return finish()
        val duration = if (grid == null) coverDuration() else UnlockFlight.duration(
            ModulePrefs.float(PrefKeys.FLUID_UNLOCK_DURATION, PrefKeys.DEFAULT_FLUID_UNLOCK_DURATION)
        )
        val start = from.coerceIn(0L,duration)
        val a = ValueAnimator.ofFloat(start.toFloat(),duration.toFloat()).apply {
            this.duration = (duration-start).coerceAtLeast(1L)
            startDelay = delay
            interpolator = LinearInterpolator()
        }
        animator = a
        try {
            if (grid == null) frame(start)
            else main.postDelayed(timeout, delay + duration + 350L)
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    if (animator !== a || grid == null) return
                    if (!root.isShown || !root.hasWindowFocus() || !sessionEnabled() ||
                        runCatching { grid.start(duration) }.isFailure) finish()
                }
                override fun onAnimationCancel(animation: Animator) {
                    if (animator === a) finish()
                }
            })
            a.addUpdateListener {
                if (animator !== a) return@addUpdateListener
                if (!sessionEnabled() || !root.isAttachedToWindow || !root.hasWindowFocus() || !root.isShown) {
                    finish()
                    return@addUpdateListener
                }
                val ok = Guard.run("$TAG.frame", false) {
                    if (grid == null) frame((it.animatedValue as Float).toLong())
                    true
                }
                if (!ok) finish()
            }
            a.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator === a) finish()
                }
            })
            a.start()
            HookEnv.log("$TAG: ${if (centerReveal) "center dismissal" else if (coverReveal) "clock cover" else "native unlock"} fly-in, ${duration}ms")
        } catch (t: Throwable) {
            finish()
            HookEnv.log("$TAG: animation failed; restored stock views",t)
        }
    }

    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { if (runningRoot?.get() === v) finish() }
    }

    private fun viewName(v: View): String =
        (v.javaClass.simpleName + " " + runCatching {
            v.resources.getResourceEntryName(v.id)
        }.getOrDefault("")).lowercase(java.util.Locale.ROOT)

    // Match the source APK's hotseat/dock/favorite names, but restrict
    // animation to a small visible launcher unit near the bottom.
    private fun findDock(v: View, root: View, output: MutableSet<View>) {
        if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0 || output.size >= 8) return
        val name = viewName(v)
        val xy = IntArray(2)
        val base = IntArray(2)
        v.getLocationOnScreen(xy)
        root.getLocationOnScreen(base)
        if (v !== root && v is ViewGroup && v.height <= root.height * .30f &&
            xy[1]+v.height/2f >= base[1]+root.height*.72f &&
            (name.contains("hotseat") || name.contains("dock") || name.contains("favorite"))) {
            output.add(v)
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) findDock(v.getChildAt(i),root,output)
    }

    private fun collect(v: View, cell: Class<*>?, output: MutableList<View>, dock: Set<View>) {
        if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0 ||
            output.size >= 96 || v in dock) return
        val name = v.javaClass.name
        if ((name.endsWith(".QSBContainer") || name.endsWith(".PageIndicatorView")) &&
            v.getGlobalVisibleRect(Rect())) {
            output.add(v)
            return
        }
        if (v is ViewGroup && (cell?.isInstance(v) == true ||
                (v.javaClass.simpleName.endsWith("CellLayout") &&
                    (name.startsWith("com.honeyspace.") || name.startsWith("com.sec.android.app.launcher."))))) {
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i)
                if (child.visibility == View.VISIBLE && child.width > 0 && child.height > 0 &&
                    child.getGlobalVisibleRect(Rect()) && output.size < 96 && child !in dock) output.add(child)
            }
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), cell, output, dock)
    }

    private fun frame(time: Long) {
        for (item in items) {
            val view = item.view.get() ?: continue
            val p = FluidUnlockMotion.progress(time - item.delay)
            if (item.dock) {
                val d = FluidUnlockMotion.dockProgress(time - item.delay)
                matrix.setTranslate(0f, view.height * (if(coverReveal) .65f else 3f) * (1f-d))
            } else {
                val scale = if(coverReveal) (1f+.48f*(1f-p)).coerceIn(.96f,1.48f) else FluidUnlockMotion.scale(p)
                matrix.setScale(scale, scale, item.anchorX, item.anchorY)
            }
            view.setAnimationMatrix(matrix)
        }
    }

    private fun finish() {
        main.removeCallbacks(timeout)
        val grid = workspace
        workspace = null
        val a = animator
        animator = null
        a?.removeAllUpdateListeners()
        a?.removeAllListeners()
        runCatching { a?.cancel() }
        runningRoot?.get()?.removeOnAttachStateChangeListener(detachListener)
        runningRoot = null
        grid?.restore()
        for (item in items) {
            val view = item.view.get() ?: continue
            runCatching {
                view.setAnimationMatrix(null)
            }
        }
        items.clear()
        coverReveal = false
        centerReveal = false
        coverTime = 0L
    }
}
