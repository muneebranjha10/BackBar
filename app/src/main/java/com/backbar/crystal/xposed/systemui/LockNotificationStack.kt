package com.backbar.crystal.xposed.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import androidx.core.view.isVisible
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.notifications.StackGeometry
import com.backbar.crystal.xposed.report.HookReporter
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * Fold only a stable run of native, already-visible notification rows. Do not
 * read their contents, reparent them, or change their animation/view states.
 * Restore each property only while it still has the value we assigned.
 */
internal object LockNotificationStack {
    private const val TAG = "LockNotificationStack"
    private const val STACK = "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private const val PANEL = "com.android.systemui.shade.NotificationPanelViewController"
    private var parentType: Class<*>? = null
    private var rowType: Class<*>? = null
    private var session: Session? = null
    private var lastHost: WeakReference<ViewGroup>? = null
    private var ownedDown = -1L
    private var originX = 0f
    private var originY = 0f
    private var tapOnCard = false
    private var panelState: Int? = null
    private var bouncerShowing = false
    private var failed = false

    fun install(): Int {
        HookReporter.stackSetting(configured())
        val root = HookEnv.findClass(ROOT) ?: return 0
        val parent = HookEnv.findClass(STACK) ?: return 0
        val row = HookEnv.findClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow") ?: return 0
        val touch = root.findMethod("dispatchTouchEvent") {
            it.declaringClass == root && it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java)) &&
                it.returnType == Boolean::class.javaPrimitiveType
        } ?: return 0
        touch.intercept { chain ->
            // A hidden or detached stack has no gesture surface. In
            // particular, never observe a bouncer's event stream.
            if (Looper.myLooper() != Looper.getMainLooper() || session == null || bouncerShowing ||
                !enabled() || PinKeyMotion.showingPanel()) return@intercept chain.proceed()
            val event = chain.args.firstOrNull() as? MotionEvent
            val window = chain.thisObject as? View
            if (event != null && window != null && guarded(false) { handle(window, event) })
                true else chain.proceed()
        } ?: return 0
        parentType = parent
        rowType = row
        // Samsung reuses notification background display lists. A stable
        // row need not get a second onDraw when the keyguard becomes visible.
        var layoutHooks = 0
        for (method in listOf("onAttachedToWindow", "onWindowFocusChanged", "onLayout")) {
            layoutHooks += parent.hookAllAfter(method) { chain, _ ->
                val group = chain.thisObject as? ViewGroup ?: return@hookAllAfter
                if (Looper.myLooper() == Looper.getMainLooper()) guarded(Unit) { watch(group) }
            }
        }
        DozeTracker.addListener(::refresh)
        val panel = HookEnv.findClass(PANEL)
        val bouncerHooks = panel.hookAllAfter("setBouncerShowing") { chain, _ ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookAllAfter
            val next = chain.thisObject.field("mBouncerShowing") as? Boolean
                ?: chain.args.firstOrNull() as? Boolean ?: return@hookAllAfter
            if (next != bouncerShowing) {
                bouncerShowing = next
                guarded(Unit) {
                    reset()
                    if (enabled()) IosNotificationCards.refresh()
                }
            }
        }
        return 1 + layoutHooks + bouncerHooks + panel.hookAllAfter("onBarStateChanged") { chain, _ ->
            val state = (chain.args.firstOrNull() as? Number)?.toInt() ?: return@hookAllAfter
            if (Looper.myLooper() == Looper.getMainLooper() && panelState != state) {
                panelState = state
                guarded(Unit) {
                    reset()
                    if (enabled()) IosNotificationCards.refresh()
                }
            }
        }
    }

    private fun configured() = GlassConfig.enabled && GlassConfig.iosNotificationCenter &&
        GlassConfig.stackNotifications

    private fun enabled() = !failed && !bouncerShowing && configured() &&
        !DozeTracker.isDozing && (panelState == null || panelState == 1)

    private inline fun <T> guarded(fallback: T, block: () -> T): T {
        if (failed) return fallback
        return try { block() } catch (t: Throwable) {
            failed = true
            runCatching { reset() }
            HookReporter.broken("$TAG.visual")
            Guard.fail(TAG, t)
            fallback
        }
    }

    private fun watch(host: ViewGroup) {
        if (!host.isAttachedToWindow || host.display?.displayId != 0 ||
            parentType?.isInstance(host) != true) return
        if (lastHost?.get() !== host) lastHost = WeakReference(host)
        if (!enabled() || session?.host?.get() === host) return
        reset()
        session = Session(host).also { it.attach(host) }
    }

    fun observe(row: View) {
        if (!enabled()) return
        val host = row.parent as? ViewGroup ?: return
        guarded(Unit) { watch(host) }
    }

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            android.os.Handler(Looper.getMainLooper()).post { refresh() }
            return
        }
        guarded(Unit) {
            HookReporter.stackSetting(configured())
            if (!enabled()) reset() else lastHost?.get()?.let(::watch)
        }
    }

    private fun clearGesture() {
        ownedDown = -1L
        originX = 0f
        originY = 0f
        tapOnCard = false
    }

    private fun reset() {
        clearGesture()
        val old = session
        session = null
        old?.detach()
    }

    private fun handle(window: View, e: MotionEvent): Boolean {
        val action = e.actionMasked
        if (action != MotionEvent.ACTION_DOWN) {
            val end = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
            if (ownedDown < 0 || ownedDown != e.downTime) {
                if (end) session?.gestureFinished()
                return false
            }
            val deck = session
            if (e.pointerCount != 1 || action == MotionEvent.ACTION_CANCEL ||
                action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
                deck?.finishPull(true, false)
            } else {
                deck?.drag(e.rawX - originX, e.rawY - originY, e.eventTime)
                if (end) deck?.finishPull(false, tapOnCard)
            }
            if (end) {
                clearGesture()
                deck?.gestureFinished()
            }
            return true
        }
        clearGesture()
        val deck = session ?: return false
        val host = deck.host.get() ?: return false
        // A focus change can end the previous stream without delivering UP.
        deck.gestureFinished()
        if (!enabled() || !host.isShown || !window.hasWindowFocus() || host.rootView !== window.rootView ||
            !deck.canInteract(host)) return false
        deck.finishPull(true, false)
        val location = IntArray(2)
        val root = window.rootView
        root.getLocationOnScreen(location)
        val y = e.rawY - location[1]
        val h = root.height.toFloat()
        val d = host.resources.displayMetrics.density
        // The clock, status bar and bottom unlock strip stay native, even
        // when a tall row's original bounds extend into one of those areas.
        if (!LockscreenGesturePolicy.middle(y, h, d) || e.pointerCount != 1) {
            deck.releaseForGesture()
            return false
        }
        if (deck.contains(e.rawX, e.rawY)) {
            val slop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
            if (!deck.beginPull(slop, e.downTime)) {
                deck.releaseForGesture()
                return false
            }
            ownedDown = e.downTime
            originX = e.rawX
            originY = e.rawY
            tapOnCard = deck.onFrontCard(e.rawY)
            return true
        }
        // Empty space is still handled by Samsung. The gesture router below
        // can request an interactive pull once the direction is known.
        if (!LockscreenGestureRouter.active()) deck.releaseForGesture()
        return false
    }

    fun pullFromMiddle(dx: Float, dy: Float, time: Long, slop: Float, downTime: Long): Boolean = guarded(false) {
        val deck = session ?: return@guarded false
        val group = deck.host.get() ?: return@guarded false
        if (ownedDown >= 0 || !enabled() || !deck.canInteract(group) ||
            !deck.beginMiddle(group, slop, dy, downTime))
            return@guarded false
        deck.drag(dx, dy, time)
        true
    }

    fun updateMiddle(dx: Float, dy: Float, time: Long) {
        if (ownedDown < 0) guarded(Unit) { session?.drag(dx, dy, time) }
    }

    fun finishMiddle(cancelled: Boolean) {
        if (ownedDown < 0) guarded(Unit) { session?.finishPull(cancelled, false) }
    }

    fun reveal(): Boolean = guarded(false) {
        val deck = session ?: return@guarded false
        val group = deck.host.get() ?: return@guarded false
        enabled() && deck.canInteract(group) && deck.reveal(group)
    }

    fun collapse(): Boolean = guarded(false) {
        val deck = session ?: return@guarded false
        val group = deck.host.get() ?: return@guarded false
        enabled() && deck.canInteract(group) && deck.collapse(group)
    }

    fun tilt(row: View): Float = session?.tilt(row) ?: 0f

    private class Row(val view: View) {
        private val background = view.field("mBackgroundNormal") as? View
        private val effect = view.field("mBackgroundNormalEffect") as? View
        private val revealClip = Rect()
        private var lastOpen = -1f
        val baseY = view.translationY
        val top = view.top + baseY
        val height = ((view.field("mActualHeight") as? Number)?.toInt() ?: view.height)
            .coerceAtMost(view.height)
        val bottom = top + height
        val baseClip = view.clipBounds
        val width = view.width
        fun hasFullHeight() = baseClip?.let {
            it.top <= 0 && it.bottom >= height && it.left < it.right && it.left < width && it.right > 0
        } ?: true
        var y = baseY
        var scale = view.scaleX
        var clip: Rect? = baseClip

        fun unchanged() = view.translationY == y && view.scaleX == scale && view.clipBounds == clip &&
            view.top + baseY == top && view.width == width && view.height >= height &&
            ((view.field("mActualHeight") as? Number)?.toInt() ?: view.height).coerceAtMost(view.height) == height

        fun apply(index: Int, next: Float, open: Float, previousBottom: Float) {
            y = next - view.top
            scale = StackGeometry.scale(index, open)
            val cut = StackGeometry.reveal(index, next, previousBottom, height)
            // Preserve Samsung's own lateral insets throughout the reveal.
            clip = if (cut == 0) baseClip else revealClip.apply {
                set(maxOf(0, baseClip?.left ?: 0), cut,
                    minOf(this@Row.width, baseClip?.right ?: this@Row.width), this@Row.height)
            }
            if (view.translationY != y) view.translationY = y
            if (view.scaleX != scale) view.scaleX = scale
            if (view.clipBounds != clip) view.clipBounds = clip
            if (lastOpen != open) {
                lastOpen = open
                background?.invalidate()
                effect?.invalidate()
            }
        }

        fun restore() {
            if (view.translationY == y && y != baseY) view.translationY = baseY
            if (view.scaleX == scale && scale != 1f) view.scaleX = 1f
            if (view.clipBounds == clip && clip != baseClip) view.clipBounds = baseClip
            background?.invalidate()
            effect?.invalidate()
        }
    }

    private class Session(group: ViewGroup) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        val host = WeakReference(group)
        private val rows = ArrayList<Row>()
        private val hit = Rect()
        private val xy = IntArray(2)
        private val accessibility = group.context.getSystemService(AccessibilityManager::class.java)
        private var expanded = false
        private var touching = false
        private val untouched = ArrayList<Row>()
        private var progress = 0f
        private var animation: ValueAnimator? = null
        private var pull: StackPull? = null
        private var anchor = 0f
        private var scheduled = false
        private val settle = Runnable {
            scheduled = false
            if (session === this && enabled()) guarded(Unit) { host.get()?.let(::fold) }
        }

        fun attach(group: ViewGroup) {
            group.addOnAttachStateChangeListener(this)
            group.viewTreeObserver.addOnPreDrawListener(this)
            schedule(group)
        }
        private fun schedule(group: ViewGroup) {
            if (scheduled || touching || expanded || rows.isNotEmpty() || !group.isShown) return
            scheduled = true
            group.postDelayed(settle, 280L)
        }
        fun detach() {
            val group = host.get()
            group?.removeCallbacks(settle)
            group?.removeOnAttachStateChangeListener(this)
            group?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            restore()
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            if (session === this) guarded(Unit) { reset() }
        }

        fun canInteract(group: ViewGroup): Boolean =
            group.isAttachedToWindow && group.hasWindowFocus() && group.isShown &&
                group.windowVisibility == View.VISIBLE && !PinKeyMotion.showingPanel() &&
                group.display?.displayId == 0 && group.rootView.height > group.rootView.width &&
                group.field("mStatusBarState")?.let { it == 1 } != false &&
                group.field("mPulsing") != true && group.field("mQsExpanded") != true &&
                accessibility?.isTouchExplorationEnabled != true

        private fun suitable(group: ViewGroup): Boolean =
            enabled() && canInteract(group) && group.alpha > .99f &&
                group.field("mIsBeingDragged") != true &&
                (group.field("mSwipeHelper").field("mIsSwiping") ?: group.field("mSwipingInProgress")) != true &&
                group.field("mInHeadsUpPinnedMode") != true && group.field("mHeadsUpAnimatingAway") != true &&
                group.field("mAnimationRunning") != true

        private fun eligible(v: View) =
            (v.field("mOnKeyguard") == true || v.field("mBackgroundNormal").field("mOnKeyguard") == true ||
                v.field("mBackgroundNormalEffect").field("mOnKeyguard") == true) &&
            v.alpha > .99f &&
            v.width > 0 && v.height > 0 && !v.isPressed && abs(v.translationX) < 1f && v.scaleY == 1f &&
            v.field("mDrawingAppearAnimation") != true && v.field("mExpandAnimationRunning") != true &&
            v.field("mShowNoBackground") != true && v.call("isPinned") != true &&
            !IosNotificationCards.headsUp(v) && v.call("isHeadsUpAnimatingAway") != true &&
            v.call("isChildInGroup") != true && v.call("isGroupExpanded") != true &&
            v.call("isGroupExpansionChanging") != true &&
            ((v.field("mClipTopAmount") as? Number)?.toInt() ?: 0) == 0 &&
            ((v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0) == 0

        private fun fold(group: ViewGroup) = build(group, 0f)

        private fun build(group: ViewGroup, initial: Float) {
            if (expanded || touching || rows.isNotEmpty() || !suitable(group)) return
            val all = ArrayList<Row>()
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (!visibleRow(child)) continue
                all.add(Row(child))
            }
            if (all.size < 2) return
            all.sortBy { it.top }
            val d = group.resources.displayMetrics.density
            val run = StackGeometry.stableRun(all.map { row ->
                val v = row.view
                StackGeometry.Slot(row.top, row.bottom, row.height > 0 &&
                    row.top >= 0f && row.bottom <= group.height && v.scaleX == 1f &&
                    row.hasFullHeight() && eligible(v))
            }, d)
            if (run.isEmpty()) return
            val candidates = all.subList(run.first, run.last + 1)
            val target = candidates.last().bottom - candidates.first().height -
                StackGeometry.depth(candidates.lastIndex) * StackGeometry.STEP_DP * d
            if (target < candidates.first().top) return
            anchor = target
            all.forEachIndexed { i, row -> if (i !in run) untouched.add(row) }
            rows.addAll(candidates)
            progress = initial
            layout(group)
        }

        private fun layout(group: ViewGroup) {
            val d = group.resources.displayMetrics.density
            var previousBottom = 0f
            for ((i, row) in rows.withIndex()) {
                val y = StackGeometry.top(i, rows.first().height.toFloat(), row.height.toFloat(),
                    anchor, row.top, d, progress)
                row.apply(i, y, progress, previousBottom)
                previousBottom = y + row.height
            }
            hit.set(rows.minOf { it.view.left }, rows.first().top.toInt(),
                rows.maxOf { it.view.right }, rows.last().bottom.toInt())
            if (progress < 1f) HookReporter.stackSurfaceDrawn()
        }

        fun contains(x: Float, y: Float): Boolean {
            if (rows.isEmpty()) return false
            val group = host.get() ?: return false
            // The parent can move without a row layout, e.g. clock repositioning.
            group.getLocationOnScreen(xy)
            return hit.contains(x.toInt() - xy[0], y.toInt() - xy[1])
        }

        fun onFrontCard(y: Float): Boolean {
            val row = rows.firstOrNull() ?: return false
            val group = host.get() ?: return false
            group.getLocationOnScreen(xy)
            return y - xy[1] >= row.view.top + row.y
        }

        fun tilt(view: View): Float {
            val index = rows.indexOfFirst { it.view === view }
            if (index < 0) return 0f
            return (.44f - .11f * StackGeometry.depth(index)) * (1f - progress) -
                .26f * (4f * progress * (1f - progress))
        }

        private fun stopAnimation() {
            val old = animation
            animation = null
            old?.cancel()
        }

        fun beginMiddle(group: ViewGroup, slop: Float, dy: Float, downTime: Long): Boolean {
            if (pull != null) return true
            if (expanded) {
                if (dy <= 0f) return false
                expanded = false
                build(group, 1f)
                if (rows.isEmpty()) { expanded = true; return false }
                if (beginPull(slop, downTime)) return true
                restore()
                expanded = true
                return false
            }
            if (dy > 0f && (rows.isEmpty() || progress == 0f)) return false
            if (rows.isEmpty()) fold(group)
            return beginPull(slop, downTime)
        }

        fun beginPull(slop: Float, downTime: Long): Boolean {
            if (pull != null) return true
            if (expanded || rows.isEmpty()) return false
            val group = host.get() ?: return false
            if (!suitable(group) || rows.any {
                    it.view.parent !== group || !it.unchanged() || !eligible(it.view)
                }) return false
            stopAnimation()
            val d = group.resources.displayMetrics.density
            pull = StackPull(progress, d, slop, anchor - rows.first().top, downTime)
            return true
        }

        fun drag(dx: Float, dy: Float, time: Long) {
            val current = pull ?: return
            progress = current.move(dx, dy, time)
            host.get()?.postInvalidateOnAnimation()
        }

        fun finishPull(cancelled: Boolean, tap: Boolean) {
            val current = pull ?: return
            pull = null
            settleTo(current.finish(cancelled, tap))
        }

        fun reveal(group: ViewGroup): Boolean {
            if (expanded) return true
            if (rows.isEmpty()) fold(group)
            if (rows.isEmpty()) return false
            pull = null
            settleTo(true)
            return true
        }

        fun collapse(group: ViewGroup): Boolean {
            if (!expanded) return false
            expanded = false
            build(group, 1f)
            if (rows.isEmpty()) { expanded = true; return false }
            settleTo(false)
            return true
        }

        private fun settleTo(open: Boolean) {
            if (rows.isEmpty()) return
            stopAnimation()
            val from = progress
            val target = if (open) 1f else 0f
            fun complete() {
                progress = target
                expanded = open
                if (open) restore() else host.get()?.let { layout(it) }
            }
            if (abs(from - target) < .001f || !ValueAnimator.areAnimatorsEnabled()) {
                complete()
                return
            }
            val next = ValueAnimator.ofFloat(0f, 1f)
            animation = next
            next.duration = (135f + 210f * abs(target - from)).toLong()
            next.interpolator = LinearInterpolator()
            next.addUpdateListener {
                if (animation === next) guarded(Unit) {
                    progress = from + (target - from) * NotificationSpring.progress(it.animatedFraction)
                    host.get()?.postInvalidateOnAnimation()
                }
            }
            next.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (this@Session.animation !== animation) return
                    this@Session.animation = null
                    guarded(Unit) { complete() }
                }
            })
            next.start()
        }

        fun releaseForGesture() {
            touching = true
            host.get()?.removeCallbacks(settle)
            scheduled = false
            restore()
        }

        fun gestureFinished() {
            if (!touching) return
            touching = false
            host.get()?.let(::schedule)
        }

        private fun restore() {
            untouched.clear()
            pull = null
            stopAnimation()
            for (row in rows) runCatching { row.restore() }
            rows.clear()
            hit.setEmpty()
        }

        override fun onPreDraw(): Boolean {
            guarded(Unit) {
                val group = host.get() ?: return@guarded
                if (!enabled()) { reset(); return@guarded }
                // Some One UI versions re-show this same host without a
                // fresh layout or a new row background display list.
                if (!group.isShown || group.windowVisibility != View.VISIBLE ||
                    !group.hasWindowFocus() || PinKeyMotion.showingPanel()) {
                    if (rows.isNotEmpty()) restore()
                    touching = false
                    expanded = false
                    return@guarded
                }
                if (rows.isEmpty()) {
                    if (expanded && visibleRows(group) < 2) expanded = false
                    schedule(group)
                    return@guarded
                }
                if (!suitable(group) || rows.any {
                        it.view.parent !== group || !it.view.isShown || !it.unchanged() || !eligible(it.view)
                    } || untouched.any {
                        it.view.parent !== group || !it.view.isShown || !it.unchanged() || it.view.alpha <= 0f
                    }) {
                    // A notification arriving, a clock layout or a transient
                    // Samsung animation must not permanently expand the deck.
                    restore()
                    schedule(group)
                    return@guarded
                }
                if (visibleRows(group) != rows.size + untouched.size) { restore(); schedule(group) }
                else if (animation != null || pull != null) layout(group)
            }
            return true
        }

        private fun visibleRow(child: View) =
            rowType?.isInstance(child) == true && child.isVisible && child.alpha > 0f

        private fun visibleRows(group: ViewGroup): Int {
            var visible = 0
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (visibleRow(child)) visible++
            }
            return visible
        }
    }
}
