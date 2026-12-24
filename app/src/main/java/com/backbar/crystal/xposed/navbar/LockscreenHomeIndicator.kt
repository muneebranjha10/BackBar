package com.backbar.crystal.xposed.navbar

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.Interpolator
import android.view.ViewTreeObserver
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.anyField
import com.backbar.crystal.xposed.systemui.PinKeyMotion
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.hookAllBefore
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.DozeTracker
import com.backbar.crystal.xposed.systemui.GlassConfig
import java.lang.ref.WeakReference

/**
 * Draw a visual-only pill in the existing shade WINDOW's overlay (after its
 * children). The native panel can be clipped or translated independently of
 * that window. Never alter its visibility, input, insets or authentication.
 */
internal object LockscreenHomeIndicator {
    private const val TAG = "LiquidBarLockPill"
    private const val PANEL = "com.android.systemui.shade.NotificationPanelView"
    private const val CONTROLLER = PANEL + "Controller"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private val main = Handler(Looper.getMainLooper())
    private var rootRef: WeakReference<View>? = null
    private var panelRef: WeakReference<Any>? = null
    private var panelView = WeakReference<View>(null)
    private var pill: Indicator? = null
    private var sheet: SwipeGlassSheet? = null
    private var originalWillNotDraw: Boolean? = null
    private var transitioningUntil = 0L
    private val afterTransition = Runnable {
        transitioningUntil = 0L
        Guard.run(TAG, Unit) { update() }
    }
    private var observer: ViewTreeObserver? = null
    private var lastReason = ""
    private var navigationMode = -1
    private var navigationReserve = 0
    private val navigationChanged = object : android.database.ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { refresh() }
    }
    private val displaySize = Point()
    private data class Swipe(val pointer: Int, val x: Float, val y: Float,
        val density: Float, val slop: Float, val source: String, val downTime: Long)
    private var swipe: Swipe? = null
    private val rate = com.backbar.crystal.xposed.hook.MotionRate()
    private var travel = 0f
    private var startedFocused = false
    private val finishCancelled: Runnable = Runnable {
        if (swipe != null) Guard.run(TAG,Unit) { release(false) }
    }
    private var baseTop = 0f
    private var settle: ValueAnimator? = null
    private var finishing = false
    private var releaseEpoch = 0
    private val touchEvents = PillTouchEvents()
    private var renewAt = 0L
    private var moveLogged = false
    private val location = IntArray(2)
    private var cachedShort = 0
    private var cachedWidth = 0
    private var cachedBottom = 0
    private var cachedBox: PillGeometry.Box? = null
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        Guard.run(TAG, Unit) { update() }
        true
    }

    fun install(): Int {
        var hooks = 0
        val rootType = HookEnv.findClass(ROOT)
        hooks += rootType.hookAllAfter("onAttachedToWindow") { chain, _ ->
            val v = chain.thisObject as? View ?: return@hookAllAfter
            v.post { attach(v) }
        }
        // Observe each verified Samsung touch route independently. A successful
        // hook registration does not imply the window actually receives a swipe.
        fun observe(source: String, event: MotionEvent) {
            Guard.run("$TAG.touch", Unit) { observeTouch(source, event) }
        }
        val rootTouch = rootType.hookAllBefore("dispatchTouchEvent") { chain ->
            val view = chain.thisObject as? View ?: return@hookAllBefore
            val event = chain.args.firstOrNull() as? MotionEvent ?: return@hookAllBefore
            if (event.actionMasked == MotionEvent.ACTION_DOWN && rootRef?.get() !== view &&
                view.isAttachedToWindow && view.display?.displayId == 0 &&
                Looper.myLooper() == Looper.getMainLooper()) Guard.run(TAG,Unit) { attach(view) }
            if (rootRef?.get() === view) observe("shade", event)
        }
        hooks += rootTouch
        val handler = HookEnv.findClass(CONTROLLER + "\$TouchHandler")
        var panelTouch = 0
        for (name in listOf("onTouch", "onTouchEvent", "handleTouch\$1")) {
            panelTouch += handler.hookAllBefore(name) { chain ->
                if (chain.thisObject.field("this\$0") !== panelRef?.get()) return@hookAllBefore
                val event = chain.args.filterIsInstance<MotionEvent>().firstOrNull() ?: return@hookAllBefore
                observe("panel", event)
            }
        }
        hooks += panelTouch
        val animatorTouch = HookEnv.findClass("com.android.systemui.keyguard.animator.KeyguardTouchAnimator")
            .hookAllBefore("onTouchEvent") { chain ->
                if (panelRef?.get().field("mKeyguardTouchAnimator") !== chain.thisObject)
                    return@hookAllBefore
                val event = chain.args.firstOrNull() as? MotionEvent ?: return@hookAllBefore
                observe("keyguard", event)
            }
        hooks += animatorTouch
        // Bottom edge events can start in the separate navigation window.
        // Observe only its native callbacks; never install an input receiver.
        val nav = HookEnv.findClass("com.android.systemui.navigationbar.views.NavigationBarView",
            "com.android.systemui.navigationbar.NavigationBarView")
        var navTouch = 0
        for (name in listOf("onInterceptTouchEvent", "onTouchEvent")) {
            navTouch += nav.hookAllBefore(name) { chain ->
                val view = chain.thisObject as? View ?: return@hookAllBefore
                if (view.display?.displayId != 0) return@hookAllBefore
                val event = chain.args.firstOrNull() as? MotionEvent ?: return@hookAllBefore
                observe("navigation", event)
            }
        }
        hooks += navTouch
        Log.i(TAG, "Swipe hooks: shade=$rootTouch panel=$panelTouch keyguard=$animatorTouch navigation=$navTouch")
        // Also discover from onDraw if the root was already attached.
        hooks += rootType.hookAllAfter("onDraw") { chain, _ ->
            val v = chain.thisObject as? View ?: return@hookAllAfter
            if (rootRef?.get() !== v && v.isAttachedToWindow) v.post { attach(v) }
            if (rootRef?.get() === v) {
                val canvas = chain.args.firstOrNull() as? Canvas ?: return@hookAllAfter
                Guard.run("$TAG.sheetBody", Unit) { sheet?.drawBody(canvas) }
            }
        }
        hooks += HookEnv.findClass(PANEL).hookAllAfter("dispatchDraw") { chain, _ ->
            val v = chain.thisObject as? View ?: return@hookAllAfter
            val controller = v.field("mTouchHandler").field("this\$0")
            if (controller != null && (panelRef?.get() !== controller || panelView.get() !== v)) {
                panelView = WeakReference(v)
                panelRef = WeakReference(controller)
                v.post {
                    discoverRoot(v)
                    update()
                    NativeFaceSwipe.observePanel(controller)
                }
            }
        }
        val controller = HookEnv.findClass(CONTROLLER)
        for (name in listOf("setBouncerShowing", "setDozing", "setViewMode", "resetViews",
                "onBarStateChanged", "onFinishInflate", "onViewAttached")) {
            hooks += controller.hookAllAfter(name) { chain, _ ->
                val owner = chain.thisObject ?: return@hookAllAfter
                panelRef = WeakReference(owner)
                val v = owner.anyField("mView","mPanelView") as? View
                v?.post { Guard.run(TAG,Unit) { discoverRoot(v); update() } }
            }
        }
        val keyguard = HookEnv.findClass("com.android.systemui.statusbar.policy.KeyguardStateControllerImpl")
        for (name in listOf("notifyKeyguardState", "notifyKeyguardGoingAway", "update")) {
            hooks += keyguard.hookAllAfter(name) { _, _ -> refresh() }
        }
        DozeTracker.addListener { refresh() }
        Log.i(TAG, "Installed hooks=" + hooks)
        return hooks
    }

    private fun discoverRoot(v: View) {
        var ancestor: View? = v
        while (ancestor != null) {
            if (ancestor.javaClass.name == ROOT) {
                attach(ancestor)
                return
            }
            ancestor = ancestor.parent as? View
        }
        val root = v.rootView
        if (root.javaClass.name == ROOT) attach(root)
    }

    private fun attach(root: View) {
        if (!root.isAttachedToWindow || root.display?.displayId != 0) return
        if (rootRef?.get() === root && pill != null) return
        detach()
        rootRef = WeakReference(root)
        navigationMode = readNavigationMode(root)
        runCatching {
            root.context.contentResolver.registerContentObserver(
                android.provider.Settings.Secure.getUriFor("navigation_mode"),false,navigationChanged)
            root.context.contentResolver.registerContentObserver(
                android.provider.Settings.Global.getUriFor("navigation_bar_gesture_while_hidden"),false,navigationChanged)
        }
        pill = Indicator().apply { setVisible(false, false) }
        sheet = SwipeGlassSheet(root).apply {
            setVisible(false, false)
            onPillTextureChanged = { pill?.invalidateSelf() }
        }
        root.overlay.add(sheet!!)
        root.overlay.add(pill!!)
        observer = root.viewTreeObserver
        observer?.addOnPreDrawListener(preDraw)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                if (rootRef?.get() === v) detach()
            }
        })
        Log.i(TAG, "Attached to shade window " + root.width + "x" + root.height)
        update()
    }

    private fun detach() {
        runCatching { rootRef?.get()?.context?.contentResolver?.unregisterContentObserver(navigationChanged) }
        navigationReserve = 0
        main.removeCallbacks(afterTransition)
        transitioningUntil = 0L
        resetMotion()
        restoreRootDrawing()
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observer = null
        pill?.let { rootRef?.get()?.overlay?.remove(it) }
        sheet?.let { it.release(); rootRef?.get()?.overlay?.remove(it) }
        sheet = null
        pill = null
        rootRef = null
        lastReason = ""
    }

    private fun report(reason: String) {
        if (reason == lastReason) return
        lastReason = reason
        Log.i(TAG, reason)
    }

    @Suppress("DEPRECATION")
    private fun update() {
        val root = rootRef?.get() ?: return
        val indicator = pill ?: return
        fun hide(reason: String) {
            if (indicator.isVisible || swipe != null || travel > 0f || settle != null || finishing) {
                resetMotion()
                sheet?.clearWallpaper()
                indicator.setVisible(false, false)
            }
            report(reason)
        }
        if (!GlassConfig.enabled || !ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false)) {
            hide("Hidden: nav bar toggle or master disabled"); return
        }
        if (!root.isAttachedToWindow || !root.isShown || root.windowVisibility != View.VISIBLE ||
            root.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
            hide("Hidden: shade window not visible"); return
        }
        val controller = panelRef?.get()
        val keyguard = controller.anyField("mKeyguardStateController","keyguardStateController")
        val ownerView = controller.anyField("mView","mPanelView") as? View
            ?: panelView.get()?.takeIf { it.field("mTouchHandler").field("this\$0") === controller }
        if (controller == null || keyguard == null || ownerView?.rootView !== root.rootView) {
            hide("Hidden: awaiting matching panel controller"); return
        }
        val state = controller.anyField("mStatusBarStateController","statusBarStateController")
        val bar = controller.field("mBarState") as? Int ?: state.call("getState") as? Int
        val visible = keyguard.field("mShowing") as? Boolean ?: keyguard.call("isShowing") as? Boolean
        val occluded = keyguard.field("mOccluded") as? Boolean ?: keyguard.call("isOccluded") as? Boolean
        val leaving = (keyguard.field("mKeyguardGoingAway") ?: keyguard.call("isKeyguardGoingAway")) == true ||
            (keyguard.field("mKeyguardFadingAway") ?: keyguard.call("isKeyguardFadingAway")) == true ||
            android.os.SystemClock.uptimeMillis() < transitioningUntil
        val doze = controller.field("mDozing") as? Boolean ?: state.call("isDozing") as? Boolean
        val panelPin = controller.field("mBouncerShowing") as? Boolean ?: root.field("mBouncerShowing") as? Boolean
        val keyguardPin = keyguard.field("mPrimaryBouncerShowing") as? Boolean
            ?: keyguard.call("isPrimaryBouncerShowing") as? Boolean
        if (DozeTracker.isDozing || PinKeyMotion.showingPanel() ||
            !SwipeVisualPolicy.eligible(bar,visible,occluded,leaving,doze,panelPin,keyguardPin,
                controller.field("mUpdateMonitor").field("mPrimaryBouncerIsOrWillBeShowing") == true ||
                    root.field("mBouncerShowing") == true)) {
            hide("Hidden: inactive lock screen or authentication UI"); return
        }
        if (controller.field("mQsController").call("getExpanded") == true) {
            hide("Hidden: quick settings expanded"); return
        }
        val display = root.display ?: return
        display.getRealSize(displaySize)
        root.getLocationOnScreen(location)
        if (!SwipeVisualPolicy.reachesBottom(root.height,location[1],displaySize.y,
                root.resources.displayMetrics.density)) {
            hide("Hidden: waiting for full lock window"); return
        }
        if (swipe != null && startedFocused && !root.hasWindowFocus()) resetMotion()
        val inset = if (navigationMode == 0) root.rootWindowInsets?.getInsetsIgnoringVisibility(
            android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0 else 0
        navigationReserve = SwipeVisualPolicy.reserve(navigationMode,inset,
            displaySize.y - location[1] - root.height,root.resources.displayMetrics.density)
        val availableBottom = minOf(root.height, displaySize.y - location[1]) - navigationReserve
        val availableWidth = minOf(displaySize.x, root.width)
        val short = minOf(displaySize.x, displaySize.y)
        if (short != cachedShort || availableWidth != cachedWidth || availableBottom != cachedBottom) {
            cachedBox = PillGeometry.calculateKeyguard(short,availableWidth,availableBottom)
            cachedShort = short
            cachedWidth = availableWidth
            cachedBottom = availableBottom
        }
        val box = cachedBox
        if (box == null) { hide("Hidden: window geometry unavailable"); return }
        val width = (box.right - box.left).toInt()
        val height = (box.bottom - box.top).toInt()
        val margin = SwipeVisualPolicy.margin(navigationMode,
            (availableBottom - box.bottom).toInt(),root.resources.displayMetrics.density)
        val center = displaySize.x / 2 - location[0]
        val left = (center - width / 2).coerceIn(0, (root.width - width).coerceAtLeast(0))
        val bottom = availableBottom - margin
        val top = bottom - height
        if (top < 0 || bottom > root.height || width <= 0 || height <= 0) {
            hide("Hidden: invalid capsule bounds"); return
        }
        baseTop = top.toFloat()
        val offset = travel.coerceIn(0f, baseTop)
        val whole = offset.toInt()
        val movingTop = top - whole
        val movingBottom = bottom - whole
        // Drawable bounds are integral. Keep the fractional travel for
        // both optical paths, including the slow final part of a return.
        indicator.subpixel = whole - offset
        sheet?.prepare()
        sheet?.move(offset, bottom - offset, root.width, root.height)
        if (offset > 0f) {
            if (originalWillNotDraw == null) {
                originalWillNotDraw = root.willNotDraw()
                if (root.willNotDraw()) root.setWillNotDraw(false)
            }
            // The clock, widgets and shortcuts already move and fade under
            // One UI. Only our own drawables should follow this finger.
        } else {
            restoreRootDrawing()
        }
        if (indicator.bounds.left != left || indicator.bounds.top != movingTop ||
            indicator.bounds.right != left + width || indicator.bounds.bottom != movingBottom) {
            indicator.setBounds(left, movingTop, left + width, movingBottom)
            indicator.invalidateSelf()
        }
        if (!indicator.isVisible) indicator.setVisible(true, false)
        if (lastReason.startsWith("Hidden:") || lastReason.isEmpty())
            report("VISIBLE: " + width + "x" + height + " at " + left + "," + top)
    }

    /**
     * Follow the native bottom band above any three-button navigation area. This animation
     * never consumes, injects, delays or modifies a MotionEvent.
     */
    private fun observeTouch(source: String, event: MotionEvent) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        val root = rootRef?.get() ?: return
        val indicator = pill ?: return
        if (event.actionMasked != MotionEvent.ACTION_DOWN && swipe == null) return
        if (!GlassConfig.enabled || !ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false)) {
            if (swipe != null) resetMotion()
            return
        }
        val active = swipe
        if (event.actionMasked != MotionEvent.ACTION_DOWN && active != null &&
            !SwipeVisualPolicy.acceptEvent(active.downTime, active.source, event.downTime, source,
                event.actionMasked == MotionEvent.ACTION_CANCEL)) {
            // A nested route may be the only one to get CANCEL when Samsung
            // takes the gesture over. Give the original route time to continue.
            if (event.actionMasked == MotionEvent.ACTION_CANCEL && active.downTime == event.downTime) {
                main.removeCallbacks(finishCancelled)
                main.postDelayed(finishCancelled,150L)
            }
            return
        }
        if (active != null && active.downTime == event.downTime) main.removeCallbacks(finishCancelled)
        if (!touchEvents.accept(event.downTime, event.eventTime, event.action, event.pointerCount))
            return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (swipe != null || settle != null || finishing) resetMotion()
                update()
                if (event.pointerCount != 1 || !indicator.isVisible) return
                root.getLocationOnScreen(location)
                val bottom = minOf(root.height + location[1], displaySize.y).toFloat()
                val screenBottom = bottom - navigationReserve
                val density = root.resources.displayMetrics.density
                if (!PillSwipeMotion.inLockBand(event.rawY,screenBottom,density,root.height)) return
                rate.request(root,1500L)
                renewAt = android.os.SystemClock.uptimeMillis() + 1000L
                moveLogged = false
                startedFocused = root.hasWindowFocus()
                swipe = Swipe(event.getPointerId(0), event.rawX, event.rawY, density,
                    ViewConfiguration.get(root.context).scaledTouchSlop.toFloat(), source, event.downTime)
            }
            MotionEvent.ACTION_MOVE -> {
                val start = swipe ?: return
                val index = event.findPointerIndex(start.pointer)
                if (event.pointerCount != 1 || index != 0) { release(false); return }
                val dx = event.rawX - start.x
                val dy = event.rawY - start.y
                if (travel == 0f && kotlin.math.abs(dx) > start.slop &&
                    kotlin.math.abs(dx) > -dy) {
                    release(false)
                    return
                }
                // One pixel of finger movement equals one pixel of travel;
                // there is no spring delay while the finger is down.
                val now = android.os.SystemClock.uptimeMillis()
                if (now >= renewAt) {
                    rate.request(root,1500L)
                    renewAt = now + 1000L
                }
                val next = PillSwipeMotion.travel(dy, baseTop)
                if (next == travel) return
                travel = next
                if (!moveLogged && travel > start.slop) {
                    moveLogged = true
                    panelRef?.get()?.let { NativeFaceSwipe.onSwipe(it) }
                }
                // Apply the newest touch position once at the next pre-draw;
                // repeated native dispatch routes must not redraw the lens.
                root.invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val start = swipe ?: return
                if (event.pointerCount != 1 || event.getPointerId(0) != start.pointer) {
                    release(false); return
                }
                val dy = event.rawY - start.y
                val dx = event.rawX - start.x
                travel = PillSwipeMotion.travel(dy, baseTop)
                val upward = PillSwipeMotion.isUpwardRelease(dx, dy, start.density, start.slop)
                release(upward)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_POINTER_UP -> {
                if (swipe != null) {
                    release(false)
                }
            }
        }
    }

    /** Immediately retire our edge on a confirmed native transition. A
     * rejected swipe can still spring back. This timeout only restores the
     * pill if One UI stays on the lock screen. It never schedules input. */
    fun onNativeTransition(panel: Any) {
        if (panelRef?.get() !== panel || pill?.isVisible != true) return
        resetMotion()
        sheet?.clearWallpaper()
        pill?.setVisible(false, false)
        main.removeCallbacks(afterTransition)
        transitioningUntil = android.os.SystemClock.uptimeMillis() + 260L
        main.postDelayed(afterTransition, 260L)
        rootRef?.get()?.invalidate()
    }

    private fun release(upward: Boolean) {
        main.removeCallbacks(finishCancelled)
        swipe = null
        if (travel <= 0f) { NativeFaceSwipe.stop(); resetMotion(); update(); return }
        if (!upward) {
            NativeFaceSwipe.stop()
            springHome()
            return
        }
        // Do not launch an independent upward animation over the stock
        // unlock. Give native dispatch the current event, then settle only
        // if keyguard is still showing. No authentication or input delay.
        finishing = true
        val epoch = ++releaseEpoch
        rootRef?.get()?.post {
            if (epoch != releaseEpoch || !finishing) return@post
            update()
            if (epoch == releaseEpoch && finishing && pill?.isVisible == true) {
                springHome()
            }
        }
    }

    private fun springHome() {
        finishing = false
        if (!ValueAnimator.areAnimatorsEnabled()) { resetMotion(); update(); return }
        animateTravel(0f, 210L, Interpolator { t ->
            // Critically damped-looking settle with exact final position.
            if (t >= 1f) 1f else
                (1.0 - (1.0 + 8.0 * t) * kotlin.math.exp(-8.0 * t)).toFloat().coerceIn(0f, 1f)
        }) {}
    }

    private fun animateTravel(target: Float, durationMs: Long, easing: Interpolator, done: () -> Unit) {
        settle?.let { it.removeAllListeners(); it.removeAllUpdateListeners(); it.cancel() }
        val anim = ValueAnimator.ofFloat(travel, target).apply {
            duration = durationMs
            interpolator = easing
        }
        rootRef?.get()?.let { rate.request(it,durationMs) }
        settle = anim
        anim.addUpdateListener {
            if (settle !== anim) return@addUpdateListener
            travel = (it.animatedValue as Float).coerceIn(0f, baseTop.coerceAtLeast(0f))
            rootRef?.get()?.invalidate()
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (settle !== anim) return
                settle = null
                travel = target
                if (target <= 0f) {
                    sheet?.reset()
                    restoreRootDrawing()
                }
                rootRef?.get()?.postInvalidateOnAnimation()
                done()
            }
        })
        anim.start()
    }

    private fun restoreRootDrawing() {
        val previous = originalWillNotDraw ?: return
        originalWillNotDraw = null
        rootRef?.get()?.let { root ->
            if (previous && !root.willNotDraw()) root.setWillNotDraw(true)
            root.invalidate()
        }
    }

    private fun resetMotion() {
        rate.run()
        main.removeCallbacks(finishCancelled)
        startedFocused = false
        swipe = null
        finishing = false
        releaseEpoch++
        val old = settle
        settle = null
        old?.removeAllListeners()
        old?.removeAllUpdateListeners()
        old?.cancel()
        travel = 0f
        sheet?.reset()
        restoreRootDrawing()
    }

    private class Indicator : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66000000
            style = Paint.Style.STROKE
        }
        private val rect = RectF()
        var subpixel = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidateSelf()
            }
        private var drawn = false
        private var glossHeight = -1f
        private val glossMatrix = android.graphics.Matrix()
        override fun draw(canvas: Canvas) {
            if (!isVisible || bounds.isEmpty) { drawn = false; return }
            val opacity = SwipeVisualPolicy.remaining(travel, rootRef?.get()?.height ?: 0)
            if (opacity <= 0f) return
            rect.set(bounds)
            rect.offset(0f, subpixel)
            val radius = rect.height() / 2f
            val glass = Guard.run("LockscreenHomeIndicator.pill", false) {
                sheet?.drawPill(canvas, rect, opacity) == true
            }
            if (glossHeight != rect.height()) {
                glossHeight = rect.height()
                paint.shader = android.graphics.LinearGradient(0f,0f,0f,glossHeight,
                    intArrayOf(Color.WHITE,0xedf6fcff.toInt(),0xbec5d5e5.toInt(),0xf9ffffff.toInt()),
                    floatArrayOf(0f,.20f,.75f,1f),android.graphics.Shader.TileMode.CLAMP)
            }
            glossMatrix.setTranslate(rect.left,rect.top)
            paint.shader?.setLocalMatrix(glossMatrix)
            val style = ModulePrefs.float(PrefKeys.NAV_BAR_STYLE,0f).toInt()
            paint.alpha = (SwipeVisualPolicy.pillTint(style,glass)*opacity).toInt()
            canvas.drawRoundRect(rect, radius, radius, paint)
            rim.color = if (glass && style in 2..3) 0x70FFFFFF else 0x66000000
            rim.alpha = (rim.alpha * opacity).toInt()
            rim.strokeWidth = maxOf(1f, rect.height() * .06f)
            canvas.drawRoundRect(rect, radius, radius, rim)
            if (!drawn) {
                drawn = true
                Log.i(TAG, "DRAWN on shade window overlay; glass=$glass")
            }
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun readNavigationMode(root: View): Int = runCatching {
        val resolver = root.context.contentResolver
        val mode = android.provider.Settings.Secure.getInt(resolver, "navigation_mode", -1)
        val gestures = android.provider.Settings.Global.getInt(resolver, "navigation_bar_gesture_while_hidden", -1)
        if (mode == -1) when (gestures) { 0 -> 0; 1 -> 2; else -> -1 } else mode
    }.getOrDefault(-1)

    fun textureChanged() {
        main.post {
            val root = rootRef?.get() ?: return@post
            if (pill?.isVisible != true || !root.isAttachedToWindow || DozeTracker.isDozing) return@post
            Guard.run(TAG,Unit) {
                sheet?.prepare(force = true)
                pill?.invalidateSelf()
            }
        }
    }

    fun wallpaperChanged(sleeping: Boolean = false) {
        sheet?.clearWallpaper()
        if (sleeping) return
        pill?.invalidateSelf()
        refresh()
    }

    fun refresh() {
        main.post {
            rootRef?.get()?.let { navigationMode = readNavigationMode(it) }
            Guard.run(TAG, Unit) { update() }
            rootRef?.get()?.postInvalidateOnAnimation()
        }
    }
}
