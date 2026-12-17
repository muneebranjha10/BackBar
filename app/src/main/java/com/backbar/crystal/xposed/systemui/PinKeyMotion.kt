package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.Transformation
import android.widget.LinearLayout
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.report.HookReporter
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Observe only keyguard view lifecycle and native pressed appearance. The
 * key spring uses a drawing matrix and the native grid keeps its own
 * input path. Never read PIN contents or replace Samsung controls.
 */
internal object PinKeyMotion : View.OnAttachStateChangeListener {
    private const val KG = "com.android.keyguard."
    private const val SAMSUNG_PANEL = KG + "KeyguardSecPINView"
    private const val SAMSUNG_KEY = KG + "SecNumPadKey"
    private const val RECOIL = "androidx.appcompat.graphics.drawable.SeslRecoilDrawable"
    private val roots = setOf(SAMSUNG_PANEL, KG + "KeyguardPINView")
    private val buttons = setOf(SAMSUNG_KEY, KG + "NumPadKey")
    private val known = WeakHashMap<ViewGroup, Boolean>()
    // Window visibility may change after the Samsung callbacks. Watch layout
    // only for the lifetime of the attached panel, with no polling while idle.
    private class LayoutWatch(root: ViewGroup) : ViewTreeObserver.OnGlobalLayoutListener {
        private val owner = WeakReference(root)
        override fun onGlobalLayout() = safe {
            val panel = owner.get() ?: return@safe
            if (session?.root === panel) session?.layoutChanged = true
            else if (enabled() && visible(panel)) observe(panel, false)
        }
    }
    private val watches = WeakHashMap<ViewGroup, LayoutWatch>()
    private val main = Handler(Looper.getMainLooper())
    // The attached view tree owns its listener. A process-wide strong
    // reference here could retain a detached keyguard window after rotation.
    private var active: WeakReference<Session>? = null
    private var session: Session?
        get() = active?.get()
        set(value) { active = value?.let { WeakReference(it) } }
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
                    if (panel != null) {
                        if (session?.root !== panel) observe(panel, false)
                        else if (session?.waitingForLayout == true) session?.rescan = true
                    }
                }
            }
        }
        // One UI can rebuild a key and replace its background when the theme
        // or orientation changes, without replacing the PIN panel.
        count += HookEnv.findClass(SAMSUNG_KEY).hookAllAfter("updateViewStyle") { chain, _ ->
            val key = chain.thisObject as? View ?: return@hookAllAfter
            if (key.javaClass.name == SAMSUNG_KEY) safe {
                val panel = panelOf(key) ?: return@safe
                if (session?.root === panel) session?.rescan = true
                else observe(panel, false)
            }
        }
        // This is the native controller's dedicated, parameterless animation.
        // Let the OEM finish starting its own feedback first. Only decorate
        // this exact phone PIN panel, never SIM, work or alternate screens.
        val feedback = HookEnv.findClass(KG + "KeyguardPinBasedInputViewController")
        if (feedback?.declaredMethods?.any { it.name == "startErrorAnimation" &&
                it.parameterCount == 0 && it.returnType == Void.TYPE } == true) {
            count += feedback.hookAllAfter("startErrorAnimation") { chain, _ ->
                if (chain.args.isEmpty()) safe {
                    val current = session ?: return@safe
                    if (chain.thisObject.field("mView") === current.root) current.showDrop()
                }
            }
        }
        HookReporter.pinSetting(GlassConfig.enabled && GlassConfig.pinKeyMotion)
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

    // Explicitly exclude every visible PIN panel from the stack gesture
    // surface, even when the decorative key effect is turned off.
    fun showingPanel(): Boolean = known.keys.any { visible(it) }

    private fun observe(root: ViewGroup, replay: Boolean) {
        if (known.put(root, true) == null) root.addOnAttachStateChangeListener(this)
        if (root.isAttachedToWindow && !watches.containsKey(root)) {
            val watch = LayoutWatch(root)
            root.viewTreeObserver.addOnGlobalLayoutListener(watch)
            watches[root] = watch
        }
        if (!enabled() || !visible(root)) {
            if (session?.root === root) stop()
            return
        }
        if (session?.root === root) {
            if (replay) session?.enter = true
            return
        }
        stop()
        val next = Session(root)
        session = next
        next.attach()
    }

    override fun onViewAttachedToWindow(v: View) = safe { observe(v as ViewGroup, false) }
    override fun onViewDetachedFromWindow(v: View) {
        val watch = watches.remove(v as ViewGroup)
        if (watch != null) runCatching {
            v.viewTreeObserver.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(watch)
        }
        safe { if (session?.root === v) stop() }
    }

    fun refresh() {
        main.post {
            safe {
                HookReporter.pinSetting(GlassConfig.enabled && GlassConfig.pinKeyMotion)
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
        private val optics = LockGlass()
        private val fit = PinPanelFit()
        private val drop = PinDrop(root)
        private var delete: Key? = null
        private val boxId = PinPanelFit.systemId(root, "password_entry_box")
        private val deleteId = PinPanelFit.systemId(root, "delete_button")
        private var generation = LockWallpaperTracker.generation

        fun showDrop() {
            if (!enabled() || !visible(root) || root.javaClass.name != SAMSUNG_PANEL ||
                keys.size != 10 || boxId == 0 || accessibility?.isTouchExplorationEnabled == true) return
            val box = root.findViewById<View>(boxId) as? ViewGroup ?: return
            val first = keys.minByOrNull { it.top }?.view ?: return
            val xy = IntArray(2)
            root.getLocationOnScreen(xy)
            val y = xy[1]
            first.getLocationOnScreen(xy)
            drop.start(box, (xy[1] - y).toFloat())
        }

        private val accessibility = root.context.getSystemService(AccessibilityManager::class.java)
        var layoutChanged = false
        var enter = true
        var rescan = false
        var waitingForLayout = true
            private set
        private var attempts = 0
        private val unclipped = ArrayList<ViewGroup>(6)
        private var nativeArrival = false
        private var lastWidth = 0
        private var lastHeight = 0

        private fun allowOverflow(group: ViewGroup) {
            if (group.clipChildren) {
                unclipped.add(group)
                group.clipChildren = false
            }
        }

        private fun resetKeys() {
            fit.restore()
            drop.stop()
            delete?.clear()
            delete = null
            keys.forEach { runCatching { it.clear() } }
            keys.clear()
            for (group in unclipped.asReversed()) runCatching {
                if (!group.clipChildren) group.clipChildren = true
            }
            unclipped.clear()
        }

        // Run only on a complete, recognized portrait phone layout. A partial
        // match must never silently fall back to decorating the original pad.
        private fun fitSamsungGrid(): Boolean {
            if (root.javaClass.name != SAMSUNG_PANEL || keys.size != 10 ||
                keys.any { it.view.javaClass.name != SAMSUNG_KEY }) return false
            val rows = keys.groupBy { it.view.parent }
            if (!PinKeyFrames.samsungRows(rows.values.map { it.size })) return false
            val grid = rows.keys.firstOrNull()?.parent as? LinearLayout ?: return false
            if (grid.orientation != LinearLayout.VERTICAL || grid.childCount != 4) return false
            val lines = rows.keys.filterIsInstance<LinearLayout>()
            if (lines.size != 4 || lines.any { it.parent !== grid ||
                    it.orientation != LinearLayout.HORIZONTAL }) return false
            val button = lines.last().findViewById<View>(deleteId) ?: return false
            if (button.javaClass.name != KG + "NumPadButton" || button.parent !== lines.last()) return false
            if (!fit.fit(root, grid, lines)) return false
            delete = Key(button, keys.last().top, optics, drop, deleting = true)
            for (key in keys) key.topRow = key.view.parent === lines.first()
            lines.forEach(::allowOverflow)
            allowOverflow(grid)
            (grid.parent as? LinearLayout)?.let(::allowOverflow)
            return true
        }

        fun attach() {
            tree.addOnPreDrawListener(this)
            root.postInvalidateOnAnimation()
        }

        fun detach() {
            try {
                if (tree.isAlive) tree.removeOnPreDrawListener(this)
            } finally {
                optics.release()
                resetKeys()
            }
        }

        private fun collect(v: View, top: Int) {
            if (v.visibility != View.VISIBLE) return
            if (v.javaClass.name in buttons) {
                // The normal and themed keys use the same Samsung key view.
                // This overlay only decorates the outside edge of that view.
                if (v.width > 0 && v.height > 0) {
                    keys.add(Key(v, top, optics, drop))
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
                if (enter || rescan || lastWidth != root.width || lastHeight != root.height) {
                    resetKeys()
                    lastWidth = root.width
                    lastHeight = root.height
                    rescan = false
                    collect(root, 0)
                    // The first pre-draw can precede the last row's layout.
                    // Retry briefly, then wait for a layout callback. Never
                    // animate a partial pad or report it as fully drawn.
                    waitingForLayout = keys.size < 10
                    if (waitingForLayout && attempts++ < 6) {
                        rescan = true
                        root.postInvalidateOnAnimation()
                        return@safe
                    }
                    if (keys.size != 10) {
                        enter = false
                        keys.clear()
                        HookReporter.pinLayout("unavailable")
                        return@safe
                    }
                    attempts = 0
                    if (!fitSamsungGrid()) {
                        resetKeys()
                        enter = false
                        waitingForLayout = true
                        HookReporter.pinLayout("unavailable")
                        return@safe
                    }
                    layoutChanged = false
                    HookReporter.pinLayout(if (fit.adjusted) "adjusted" else "reference")
                    nativeArrival = (root.field("mAppearAnimator") as? ValueAnimator)?.isStarted == true
                } else if (layoutChanged && keys.isNotEmpty()) {
                    layoutChanged = false
                    if (!fit.refresh()) {
                        resetKeys()
                        rescan = true
                        root.postInvalidateOnAnimation()
                        return@safe
                    }
                }
                if (generation != LockWallpaperTracker.generation) {
                    generation = LockWallpaperTracker.generation
                    optics.release()
                    keys.forEach { it.view.invalidate() }
                }
                for (key in keys) key.render(enter, nativeArrival)
                delete?.render(enter, nativeArrival)
                enter = false
            }
            // Never hold or cancel a platform frame.
            return true
        }
    }

    private class Key(val view: View, val top: Int, val optics: LockGlass, private val drop: PinDrop,
                      val deleting: Boolean = false) {
        var topRow = false
        private var pose = PinKeyFrames.rest
        private var pressed = false
        private var halo: Halo? = null
        private var motion: Animation? = null
        private var lightAnimation: ValueAnimator? = null

        fun render(entering: Boolean, nativeArrival: Boolean) {
            if (!view.isAttachedToWindow || !view.isShown ||
                view.isAccessibilityFocused || view.width <= 0 || view.height <= 0) {
                clear()
                return
            }
            val fresh = halo == null
            val background = view.background
            val glass = halo ?: Halo(view, background, optics, deleting)
            val rect = background?.bounds
            if (deleting && rect != null && !rect.isEmpty && rect.left >= 0 && rect.top >= 0 &&
                rect.right <= view.width && rect.bottom <= view.height) glass.bounds = rect
            else glass.setBounds(0, 0, view.width, view.height)
            if (fresh) {
                halo = glass
                view.overlay.add(glass)
                glass.invalidateSelf()
            }
            // Samsung also drives its recoil via drawable state. Use only the
            // presentation flag, with no touch listener or pointer coordinates.
            // Keep the glass in place during the controller's rejection
            // animation, even if it briefly disables the native keys.
            val down = view.isEnabled && (view.isPressed ||
                background?.state?.contains(android.R.attr.state_pressed) == true)
            val phase = PinKeyFrames.phase(entering, pressed, down)
            if (phase == PinKeyFrames.Phase.KEEP) return
            if (phase == PinKeyFrames.Phase.PRESS) drop.stop()
            pressed = down
            val arriving = phase == PinKeyFrames.Phase.ARRIVE
            val from = pose
            val length = when {
                arriving -> PinKeyFrames.ARRIVE_MS
                down && !deleting -> PinKeyFrames.HOLD_MS
                down -> PinKeyFrames.PRESS_MS
                else -> PinKeyFrames.RELEASE_MS
            }
            fun sample(t: Float) = if (arriving) PinKeyFrames.entrance(t, nativeArrival)
                else if (down && !deleting) PinKeyFrames.sustain(from, t, false, topRow)
                else if (down) PinKeyFrames.contact(from, true, t, true)
                else PinReference.release(from, t, deleting)

            // Drive the glass separately. An OEM animation can already own
            // View.animation or replace it halfway through the entrance.
            lightAnimation?.cancel()
            val native = view.animation?.takeIf { it !== motion && !it.hasEnded() }
            lightAnimation = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = length
                interpolator = LinearInterpolator()
                addUpdateListener {
                    if (halo !== glass) return@addUpdateListener
                    val frame = sample(it.animatedFraction)
                    pose = frame
                    glass.illuminate(frame.light)
                }
                start()
            }
            if (native != null) return
            val tween = object : Animation() {
                override fun applyTransformation(time: Float, transform: Transformation) {
                    if (motion !== this) return
                    val frame = sample(time)
                    transform.matrix.setScale(frame.scale, frame.scale, view.width * .5f, view.height * .5f)
                    val diameter = minOf(view.width, view.height)
                    transform.matrix.postTranslate(frame.lateral * diameter, frame.shift * diameter)
                    transform.alpha = frame.alpha
                }
            }
            tween.interpolator = LinearInterpolator()
            tween.duration = length
            tween.fillAfter = down
            motion = tween
            view.startAnimation(tween)
        }

        fun clear() {
            lightAnimation?.cancel()
            lightAnimation = null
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
    private class Halo(private val owner: View, background: Drawable?,
                       private val optics: LockGlass, private val deleting: Boolean) : Drawable() {
        private val density = owner.resources.displayMetrics.density
        private val sweep = Matrix()
        private val samsung = background?.javaClass?.name == RECOIL
        private val darkGlass = if (samsung && background is LayerDrawable && background.numberOfLayers > 0) {
            // One UI swaps the base oval for dark glass on light wallpapers.
            val fill = background.getDrawable(background.numberOfLayers - 1) as? GradientDrawable
            val shade = fill?.color?.defaultColor
            shade != null && Color.alpha(shade) != 0 && Color.luminance(shade) < .35f
        } else false
        private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = .95f * density
        }
        private var light = 0f
        private var opacity = 255
        private var reported = false
        private var radius = 0f

        override fun onBoundsChange(bounds: Rect) {
            radius = PinKeyFrames.radius(bounds.width(), bounds.height(), rim.strokeWidth)
            if (deleting) radius *= .72f
            if (radius <= 0f) return
            // Feather the center so the native label stays legible. Follow
            // the existing circular edge rather than adding a smaller disc.
            val hue = if (darkGlass) Color.BLACK else Color.WHITE
            surface.shader = RadialGradient(bounds.exactCenterX(), bounds.exactCenterY(), radius,
                intArrayOf((hue and 0xffffff) or 0x65_000000, (hue and 0xffffff) or 0xB0_000000.toInt(), hue),
                floatArrayOf(0f, .46f, 1f), Shader.TileMode.CLAMP)
            rim.shader = LinearGradient(bounds.left.toFloat(), bounds.top.toFloat(),
                bounds.left + bounds.width() * .58f, bounds.bottom.toFloat(),
                intArrayOf(0xCBFFFFFF.toInt(), 0x32FFFFFF, 0x12FFFFFF, 0x92FFFFFF.toInt()),
                floatArrayOf(0f, .34f, .64f, 1f), Shader.TileMode.CLAMP)
        }

        fun illuminate(value: Float) {
            if (light == value) return
            light = value
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            if (radius < 8f * density) return
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            if (deleting && light <= 0f) return
            if (!deleting) optics.key(canvas, owner, cx, cy, radius, light)
            val base = if (deleting) 0f else if (samsung) .09f else .13f
            val highlight = if (deleting) .36f else .68f
            sweep.setRotate(light * 38f, cx, cy)
            rim.shader?.setLocalMatrix(sweep)
            surface.alpha = (opacity * (base + light * highlight)).roundToInt().coerceIn(0, 255)
            rim.alpha = (opacity * (if (deleting) light * .62f else .69f + .30f * light))
                .roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, radius, surface)
            canvas.drawCircle(cx, cy, radius, rim)
            if (!reported && !deleting) {
                reported = true
                HookReporter.pinSurfaceDrawn()
            }
        }

        override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { surface.colorFilter = filter; invalidateSelf() }
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
