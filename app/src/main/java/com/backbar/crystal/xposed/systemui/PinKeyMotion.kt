package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.Transformation
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.report.HookReporter
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Observe only keyguard view lifecycle and native pressed appearance. The
 * projection lives in Animation's drawing matrix. No changes to layout,
 * touch dispatch, backgrounds, labels, credential views or validation.
 */
internal object PinKeyMotion : View.OnAttachStateChangeListener {
    private const val KG = "com.android.keyguard."
    private val roots = setOf(KG + "KeyguardSecPINView", KG + "KeyguardPINView")
    private val buttons = setOf(KG + "SecNumPadKey", KG + "NumPadKey")
    private val known = WeakHashMap<ViewGroup, Boolean>()
    private val main = Handler(Looper.getMainLooper())
    private var session: Session? = null
    private var failed = false

    fun install(): Int {
        if (buttons.none { HookEnv.findClass(it) != null }) return 0
        val panels = roots.mapNotNull { HookEnv.findClass(it) }
        if (panels.isEmpty()) return 0
        var count = 0
        val bases = listOf("KeyguardSecPinBasedInputView", "KeyguardPinBasedInputView")
            .mapNotNull { HookEnv.findClass(KG + it) }
        for (type in (panels + bases).distinct()) {
            for (method in listOf("onFinishInflate", "onAttachedToWindow", "onVisibilityChanged",
                    "onWindowVisibilityChanged", "startAppearAnimation", "onLayout")) {
                count += type.hookAllAfter(method) { chain, _ ->
                    val v = chain.thisObject as? ViewGroup ?: return@hookAllAfter
                    if (v.javaClass.name in roots) safe { observe(v, method == "startAppearAnimation") }
                }
            }
        }
        // Some builds inherit every layout method on the root. Limit this
        // fallback to the two specific key classes and their exact PIN parent.
        for (name in buttons) {
            count += HookEnv.findClass(name).hookAllAfter("onLayout") { chain, _ ->
                val key = chain.thisObject as? View ?: return@hookAllAfter
                if (key.javaClass.name in buttons) safe {
                    val panel = panelOf(key)
                    if (panel != null && session?.root !== panel) observe(panel, false)
                }
            }
        }
        DozeTracker.addListener(::refresh)
        return count
    }

    private fun panelOf(v: View): ViewGroup? {
        var parent = v.parent as? ViewGroup
        while (parent != null) {
            if (parent.javaClass.name in roots) return parent
            parent = parent.parent as? ViewGroup
        }
        return null
    }

    private inline fun safe(block: () -> Unit) {
        if (failed || Looper.myLooper() != Looper.getMainLooper()) return
        try {
            block()
        } catch (_: Throwable) {
            failed = true
            runCatching { stop() }
            // Only the feature's availability is reported.
            HookReporter.broken("PinKeyMotion.visual")
        }
    }

    private fun enabled() = GlassConfig.enabled && GlassConfig.pinKeyMotion &&
        !DozeTracker.isDozing && ValueAnimator.areAnimatorsEnabled()

    private fun visible(root: ViewGroup) = root.isAttachedToWindow && root.isShown &&
        root.windowVisibility == View.VISIBLE && root.display?.displayId == 0

    private fun observe(root: ViewGroup, replay: Boolean) {
        if (known.put(root, true) == null) root.addOnAttachStateChangeListener(this)
        if (!enabled() || !visible(root)) {
            if (session?.root === root) stop()
            return
        }
        if (session?.root === root) {
            if (replay) session?.enter = true
            return
        }
        stop()
        session = Session(root).also { it.attach() }
    }

    override fun onViewAttachedToWindow(v: View) = safe { observe(v as ViewGroup, false) }
    override fun onViewDetachedFromWindow(v: View) = safe { if (session?.root === v) stop() }

    fun refresh() {
        main.post {
            safe {
                if (!enabled()) stop()
                else known.keys.firstOrNull { visible(it) }?.let { observe(it, false) }
            }
        }
    }

    private fun stop() {
        val previous = session
        session = null
        previous?.detach()
    }

    private class Session(val root: ViewGroup) : ViewTreeObserver.OnPreDrawListener {
        private val tree = root.viewTreeObserver
        private val keys = ArrayList<Key>(10)
        private val accessibility = root.context.getSystemService(AccessibilityManager::class.java)
        var enter = true

        fun attach() {
            tree.addOnPreDrawListener(this)
            root.postInvalidateOnAnimation()
        }

        fun detach() {
            if (tree.isAlive) tree.removeOnPreDrawListener(this)
            keys.forEach { runCatching { it.clear() } }
            keys.clear()
        }

        private fun collect(v: View, top: Int) {
            if (v.javaClass.name in buttons) {
                if (v.field("mIsImagePinLock") != true && v.width > 0 && v.height > 0) {
                    keys.add(Key(v, top))
                }
            } else if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    val child = v.getChildAt(i)
                    collect(child, top + child.top)
                }
            }
        }

        override fun onPreDraw(): Boolean {
            safe {
                if (session !== this || !enabled() || !visible(root) ||
                    accessibility?.isTouchExplorationEnabled == true) {
                    if (session === this) stop()
                    return@safe
                }
                if (root.width == 0 || root.height == 0 || root.alpha <= 0f) return@safe
                if (enter) {
                    keys.forEach { it.clear() }
                    keys.clear()
                    collect(root, 0)
                    if (keys.isEmpty()) return@safe
                    val first = keys.minOf { it.top }
                    val span = (keys.maxOf { it.top } - first).coerceAtLeast(1)
                    for (key in keys) key.delay = PinKeyFrames.stagger((key.top - first).toFloat() / span)
                }
                for (key in keys) key.render(enter)
                enter = false
            }
            // Never hold or cancel a platform frame.
            return true
        }
    }

    private class Key(private val view: View, val top: Int) {
        var delay = 0L
        private var pose = PinKeyFrames.rest
        private var pressed = false
        private var halo: Halo? = null
        private var motion: Animation? = null

        fun render(entering: Boolean) {
            if (!view.isAttachedToWindow || !view.isShown || !view.isEnabled ||
                view.isFocused || view.isAccessibilityFocused || view.width <= 0 || view.height <= 0 ||
                (view.animation != null && view.animation !== motion)) {
                clear()
                return
            }
            val fresh = halo == null
            val glass = halo ?: Halo(view.resources.displayMetrics.density).also {
                halo = it
                view.overlay.add(it)
            }
            glass.setBounds(0, 0, view.width, view.height)
            val down = view.isPressed
            if (!entering && !fresh && down == pressed) return
            pressed = down
            val arriving = entering && !down
            val from = pose
            val tween = object : Animation() {
                override fun applyTransformation(time: Float, transform: Transformation) {
                    if (motion !== this) return
                    val frame = if (arriving) PinKeyFrames.entrance(time)
                        else PinKeyFrames.contact(from, down, time)
                    pose = frame
                    transform.matrix.setScale(frame.scale, frame.scale, view.width * .5f, view.height * .5f)
                    transform.matrix.postTranslate(0f, frame.shift * minOf(view.width, view.height))
                    transform.alpha = frame.alpha
                    glass.illuminate(frame.light)
                }
            }
            tween.interpolator = LinearInterpolator()
            tween.startOffset = if (arriving) delay else 0L
            tween.duration = when {
                arriving -> PinKeyFrames.ARRIVE_MS
                down -> PinKeyFrames.PRESS_MS
                else -> PinKeyFrames.RELEASE_MS
            }
            tween.fillAfter = down
            motion = tween
            view.startAnimation(tween)
        }

        fun clear() {
            val own = motion
            motion = null
            if (own != null && view.animation === own) view.clearAnimation()
            halo?.let { view.overlay.remove(it) }
            halo = null
            pose = PinKeyFrames.rest
            pressed = false
        }
    }

    /** Non-interactive glass highlight. Keep the OEM ripple and text underneath. */
    private class Halo(private val density: Float) : Drawable() {
        private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = .65f * density
        }
        private var light = 0f
        private var opacity = 255

        override fun onBoundsChange(bounds: Rect) {
            if (bounds.isEmpty) return
            rim.shader = LinearGradient(0f, 0f, bounds.width() * .58f, bounds.height().toFloat(),
                intArrayOf(0xCBFFFFFF.toInt(), 0x32FFFFFF, 0x12FFFFFF, 0x92FFFFFF.toInt()),
                floatArrayOf(0f, .34f, .64f, 1f), Shader.TileMode.CLAMP)
        }

        fun illuminate(value: Float) {
            if (light == value) return
            light = value
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            val radius = minOf(bounds.width(), bounds.height()) * .43f
            if (radius < 8f * density) return
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            surface.color = Color.WHITE
            surface.alpha = (opacity * (.105f + light * .38f)).roundToInt().coerceIn(0, 255)
            rim.alpha = (opacity * (.64f + .35f * light)).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, radius, surface)
            canvas.drawCircle(cx, cy, radius, rim)
        }

        override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { surface.colorFilter = filter; invalidateSelf() }
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
