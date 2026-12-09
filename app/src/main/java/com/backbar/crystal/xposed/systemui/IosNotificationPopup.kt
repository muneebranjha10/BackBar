package com.backbar.crystal.xposed.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.LinearInterpolator
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Optional unlocked native heads-up banner treatment. Never creates an overlay,
 * reads notification contents, changes posting/dismissal, or alters shade layout.
 * The OEM owns lifetime, touches, accessibility and notification privacy.
 */
internal object IosNotificationPopup {
    private const val ROW = "${SystemUiModule.PACKAGE}.statusbar.notification.row.ExpandableNotificationRow"
    private const val BACKGROUND = "${SystemUiModule.PACKAGE}.statusbar.notification.row.NotificationBackgroundView"
    private val main = Handler(Looper.getMainLooper())
    private val motions = WeakHashMap<View, Motion>()
    private val backgrounds = WeakHashMap<View, WeakReference<View>>()

    private class Motion {
        var phase = 0 // 0: unseen, 1: entering/shown, 2: leaving
        var animator: ValueAnimator? = null
        var originalPivotX = 0f
        var originalPivotY = 0f
        var lastX = 1f
        var lastY = 1f
        var ownsTransform = false
    }

    private fun enabled() = GlassConfig.enabled && !GlassConfig.powerPaused &&
        ModulePrefs.boolean(PrefKeys.NOTIFICATIONS, false) && !DozeTracker.isDozing

    private fun unlocked(row: View): Boolean = row.field("mOnKeyguard") != true &&
        runCatching { row.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false }
            .getOrDefault(false)

    private fun pinned(row: View) = row.call("isPinned") == true
    private fun away(row: View) = row.call("isHeadsUpAnimatingAway") == true ||
        row.field("mHeadsUpAnimatingAway") == true
    private fun eligible(row: View) = enabled() && unlocked(row) && row.isAttachedToWindow &&
        (pinned(row) || away(row))

    private fun rowOf(view: View): View? {
        var current = view.parent
        repeat(8) {
            val candidate = current as? View ?: return null
            if (generateSequence(candidate.javaClass as Class<*>?) { it.superclass }
                    .any { it.name == ROW }) return candidate
            current = candidate.parent
        }
        return null
    }

    fun install(): Int {
        var count = 0
        val rowClass = HookEnv.findClass(ROW)
        count += rowClass.hookAllAfter("setPinned") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.pinned", Unit) { sync(row) }
        }
        count += rowClass.hookAllAfter("setHeadsUpAnimatingAway") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.away", Unit) { sync(row) }
        }
        count += rowClass.hookAllAfter("onDetachedFromWindow") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.detach", Unit) { cleanup(row) }
        }
        // Draw after native geometry is established. An absent/stale/excluded
        // capture leaves the original background visible, never a blank card.
        count += HookEnv.findClass(BACKGROUND).hookAll("onDraw") { chain ->
            val view = chain.thisObject as? View ?: return@hookAll chain.proceed()
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@hookAll chain.proceed()
            val result = chain.proceed()
            Guard.run("IosNotificationPopup.draw", Unit) {
                val row = rowOf(view)
                if (row == null || !eligible(row)) {
                    if (backgrounds.remove(view) != null) ComposeLiquidGlass.stopCrystalView(view)
                    if (row != null && motions.containsKey(row)) cleanup(row)
                } else {
                    backgrounds[view] = WeakReference(row)
                    sync(row)
                    material(view, row, canvas)
                }
            }
            result
        }
        DozeTracker.addListener(::refresh)
        return count
    }

    private fun sync(row: View) {
        if (!eligible(row)) {
            cleanup(row)
            return
        }
        val motion = motions.getOrPut(row) { Motion() }
        if (pinned(row) && !away(row)) {
            if (motion.phase != 1 && row.width > 0 && row.height > 0) {
                motion.phase = 1
                animate(row, motion, entering = true)
            }
        } else if (away(row) && motion.phase == 1) {
            motion.phase = 2
            animate(row, motion, entering = false)
        }
    }

    private fun animate(row: View, motion: Motion, entering: Boolean) {
        // Never take over an OEM scale animation. On collision leave it stock.
        motion.animator?.cancel()
        motion.animator = null
        if (!motion.ownsTransform && (kotlin.math.abs(row.scaleX - 1f) > 0.01f ||
                    kotlin.math.abs(row.scaleY - 1f) > 0.01f)) return
        if (!motion.ownsTransform) {
            motion.originalPivotX = row.pivotX
            motion.originalPivotY = row.pivotY
            motion.ownsTransform = true
            motion.lastX = row.scaleX
            motion.lastY = row.scaleY
            row.pivotX = if (row.layoutDirection == View.LAYOUT_DIRECTION_RTL) row.width.toFloat() else 0f
            row.pivotY = 0f
        }
        val fromX = if (entering) 0.13f else row.scaleX
        val fromY = if (entering) 0.15f else row.scaleY
        val ref = WeakReference(row)
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (entering) 540L else 360L
            interpolator = LinearInterpolator()
        }
        motion.animator = animator
        animator.addUpdateListener { animation ->
            val target = ref.get() ?: run { animation.cancel(); return@addUpdateListener }
            if (!eligible(target) || !ownsScale(target, motion)) {
                animation.cancel()
                return@addUpdateListener
            }
            val t = animation.animatedValue as Float
            // Measured visual keyframes: tiny horizontal capsule, descending
            // native row, quick horizontal expansion, very slight settle.
            val sx = if (entering) sample(t, floatArrayOf(0f, .25f, .42f, .63f, .83f, 1f),
                floatArrayOf(fromX, .16f, .31f, .73f, 1.015f, 1f))
                else sample(t, floatArrayOf(0f, .22f, .52f, .79f, 1f),
                    floatArrayOf(fromX, fromX * .95f, fromX * .60f, .24f, .13f))
            val sy = if (entering) sample(t, floatArrayOf(0f, .25f, .42f, .63f, .83f, 1f),
                floatArrayOf(fromY, .19f, .48f, .84f, 1.02f, 1f))
                else sample(t, floatArrayOf(0f, .22f, .52f, .79f, 1f),
                    floatArrayOf(fromY, fromY * .95f, fromY * .57f, .24f, .15f))
            target.scaleX = sx
            target.scaleY = sy
            motion.lastX = sx
            motion.lastY = sy
            backgrounds.entries.forEach { (background, owner) ->
                if (owner.get() === target) background.postInvalidateOnAnimation()
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                val target = ref.get() ?: return
                if (motion.animator !== animation) return
                motion.animator = null
                // Never hold an OEM row shrunk after its own animation ends.
                restore(target, motion)
            }
        })
        animator.start()
    }

    private fun sample(t: Float, times: FloatArray, values: FloatArray): Float {
        val x = t.coerceIn(0f, 1f)
        val i = (1 until times.size).firstOrNull { x <= times[it] } ?: times.lastIndex
        val fraction = ((x - times[i - 1]) / (times[i] - times[i - 1])).coerceIn(0f, 1f)
        val eased = fraction * fraction * (3f - 2f * fraction)
        return values[i - 1] + (values[i] - values[i - 1]) * eased
    }

    private fun ownsScale(row: View, motion: Motion) = motion.ownsTransform &&
        kotlin.math.abs(row.scaleX - motion.lastX) < .015f &&
        kotlin.math.abs(row.scaleY - motion.lastY) < .015f

    private fun restore(row: View, motion: Motion) {
        if (!motion.ownsTransform) return
        // Respect native scale changes that occurred while our animation ran.
        if (ownsScale(row, motion)) {
            row.scaleX = 1f
            row.scaleY = 1f
        }
        row.pivotX = motion.originalPivotX
        row.pivotY = motion.originalPivotY
        motion.ownsTransform = false
    }

    private fun cleanup(row: View) {
        motions.remove(row)?.let { motion ->
            motion.animator?.cancel()
            restore(row, motion)
        }
        val iterator = backgrounds.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.value.get() === row) {
                ComposeLiquidGlass.stopCrystalView(item.key)
                iterator.remove()
            }
        }
    }

    fun refresh() {
        main.post {
            val rows = motions.keys.toList()
            rows.forEach { row -> if (!eligible(row)) cleanup(row) }
            backgrounds.keys.toList().forEach { it.invalidate() }
        }
    }

    private fun material(view: View, row: View, canvas: Canvas) {
        if (!canvas.isHardwareAccelerated || !view.isShown || view.isPressed ||
            row.isPressed || view.field("mExpandAnimationRunning") == true ||
            row.field("mOnKeyguard") == true || !ComposeLiquidGlass.isViewCaptureAvailable) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val stock = view.field("mBackground") as? Drawable ?: run { ComposeLiquidGlass.stopCrystalView(view); return }
        if (stock.field("mIsPressed") == true ||
            (stock.field("mAnimator") as? ValueAnimator)?.isRunning == true) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val rect = Rect(stock.bounds)
        val radii = view.field("mCornerRadii") as? FloatArray ?: run { ComposeLiquidGlass.stopCrystalView(view); return }
        if (rect.isEmpty || radii.size < 8 || radii.any { !it.isFinite() || it < 0f }) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val top = ((view.field("mClipTopAmount") as? Number)?.toInt() ?: 0).coerceAtLeast(rect.top)
        val bottomClip = ((view.field("mClipBottomAmount") as? Number)?.toInt() ?: 0).coerceAtLeast(0)
        val actualHeight = (view.field("mActualHeight") as? Number)?.toInt()?.takeIf { it > 0 } ?: view.height
        val bottom = (actualHeight - bottomClip).coerceAtMost(rect.bottom)
        val opacity = ((view.field("mDrawableAlpha") as? Number)?.toInt() ?: stock.alpha).coerceIn(0,255)
        if (top >= bottom || opacity == 0) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val surface = GlassConfig.surface(PrefKeys.HEADS_UP)
        val density = view.resources.displayMetrics.density
        val dark = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val tint = if (dark) 0x38000000 else 0x38FFFFFF
        val save = canvas.save()
        try {
            canvas.clipRect(rect.left, top, rect.right, bottom)
            ComposeLiquidGlass.drawView(view, canvas, rect.left.toFloat(), rect.top.toFloat(),
                rect.width().toFloat(), rect.height().toFloat(), radii.copyOf(8),
                8f * density, tint, surface.style.copy(crystal = true, overlay = false,
                    edgeScale = .82f, refraction = surface.style.refraction * .9f,
                    reflection = surface.style.reflection * 1.2f, rim = surface.style.rim * 1.25f,
                    rimWidthScale = 1.15f),
                opacity / 255f, openSmallEdges = true, trackViewScale = true)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
