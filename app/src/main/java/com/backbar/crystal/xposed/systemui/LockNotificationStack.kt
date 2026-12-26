package com.backbar.crystal.xposed.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.os.Looper
import android.os.Build
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import androidx.core.view.isVisible
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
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
    private var gesturesInstalled = false
    private var parentType: Class<*>? = null
    private var rowType: Class<*>? = null
    private var session: Session? = null
    private var lastHost: WeakReference<ViewGroup>? = null
    private enum class Dispatch { PLATFORM, CONSUME, HANDOFF }
    private var tracking = -1L
    private var trackingSlop = 0f
    private var ownedDown = -1L
    // Visual sessions can reset between DOWN and UP. Android must still
    // receive a complete gesture, or none if we already cancelled its DOWN.
    private val touchClaim = StackTouchClaim()
    private var originX = 0f
    private var originY = 0f
    private var tapOnCard = false
    private var panelState: Int? = null
    private var bouncerShowing = false
    private var failed = false
    private var recoveryUsed = false
    private val resumeVisuals: Runnable = Runnable {
        if (failed && !recoveryUsed && configured() && !DozeTracker.isDozing) {
            failed = false
            recoveryUsed = true
            guarded(Unit) { lastHost?.get()?.let(::watch) }
        }
    }
    private var controller = WeakReference<Any>(null)
    private var closing = false

    // Let SystemUI present overflowing, grouped or icon-only notifications.
    // Keep the platform keyguard, authorization and user-switch checks intact.
    private fun lockedShade(group: ViewGroup, open: Boolean): Boolean {
        val owner = controller.get() ?: return false
        val view = owner.field("mView") as? View ?: return false
        if (!enabled() || view.rootView !== group.rootView || !group.hasWindowFocus() ||
            owner.field("mBarState") != 1 || owner.field("mBouncerShowing") == true ||
            PinKeyMotion.showingPanel() || group.field("mQsExpanded") == true) return false
        val method = owner.javaClass.findMethod("goToLockedShade") { it.parameterCount == 0 } ?: return false
        return !open || runCatching { method.invoke(owner); true }.getOrDefault(false)
    }

    private fun showList(group: ViewGroup) = lockedShade(group, open = true)

    // One UI builds do not all expose mStatusBarState on the list. Trust
    // the panel only for its own window; never infer keyguard from a missing
    // field or use another window's cached state.
    private fun keyguardHost(group: ViewGroup): Boolean {
        val hostState = (group.field("mStatusBarState") as? Number)?.toInt()
        return StackHostState.isKeyguard(hostState) {
            val owner = controller.get()
            val view = owner.field("mView") as? View
            if (view == null || view.rootView !== group.rootView) null
            else (owner.field("mBarState") as? Number)?.toInt()
                ?: owner.field("mStatusBarStateController").call("getState") as? Int ?: panelState
        }
    }

    // A Samsung group has one direct list row plus native child backgrounds
    // inside its NotificationChildrenContainer. Use the summary only for host
    // checks. No child is ever promoted to a new independently moving card.
    internal fun stackOwner(row: View): View? {
        val container = row.parent as? ViewGroup ?: return null
        if (parentType?.isInstance(container) == true) return row
        if (container.javaClass.name !=
            "com.android.systemui.statusbar.notification.stack.NotificationChildrenContainer") return null
        val summary = container.parent as? View ?: return null
        if (rowType?.isInstance(summary) != true || parentType?.isInstance(summary.parent) != true)
            return null
        return summary.takeIf { StackMaterial.linkedChild(
            container.field("mContainingNotification") === summary,
            summary.field("mChildrenContainer") === container,
            row.field("mNotificationParent") === summary) }
    }

    internal fun inKeyguardHost(row: View): Boolean {
        val group = stackOwner(row)?.parent as? ViewGroup ?: return false
        return keyguardHost(group)
    }

    fun install(): Int {
        HookReporter.stackSetting(configured())
        val root = HookEnv.findClass(ROOT)
        val parent = HookEnv.findClass(STACK) ?: return 0
        val row = HookEnv.findClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow") ?: return 0
        val touch = root?.findMethod("dispatchTouchEvent") {
            it.declaringClass == root && it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java)) &&
                it.returnType == Boolean::class.javaPrimitiveType
        }
        // Background glass can still identify a real keyguard host when a ROM
        // does not expose a compatible touch override. Never move rows there.
        parentType = parent
        rowType = row
        val touchObserver = touch?.intercept { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
            val event = chain.args.firstOrNull() as? MotionEvent ?: return@intercept chain.proceed()
            val window = chain.thisObject as? View ?: return@intercept chain.proceed()
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) touchClaim.clear()
            val terminal = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
            val mine = touchClaim.owns(window, event.downTime)
            if (mine && terminal) touchClaim.clear()
            if (!enabled() || PinKeyMotion.showingPanel()) return@intercept if (mine) true else chain.proceed()
            if (action == MotionEvent.ACTION_DOWN && session == null)
                guarded(Unit) { lastHost?.get()?.let(::watch) }
            when (guarded(Dispatch.PLATFORM) { handle(window, event) }) {
                Dispatch.PLATFORM -> if (mine) true else chain.proceed()
                Dispatch.CONSUME -> {
                    if (action == MotionEvent.ACTION_DOWN) touchClaim.claim(window, event.downTime)
                    true
                }
                Dispatch.HANDOFF -> {
                    if (!terminal) touchClaim.claim(window, event.downTime)
                    // The original DOWN went to Samsung so that an ordinary
                    // tap or long press works. Cancel it once, before Samsung
                    // can turn the first vertical MOVE into a shade drag.
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    try { chain.proceedWithArgs { it[0] = cancel } }
                    finally { cancel.recycle() }
                    guarded(Unit) { takeOver(event) }
                    true
                }
            }
        }
        gesturesInstalled = touchObserver != null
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
            controller = WeakReference(chain.thisObject)
            LockClearance.observe(chain.thisObject)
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
        return (if (gesturesInstalled) 1 else 0) + layoutHooks + bouncerHooks + panel.hookAllAfter("onBarStateChanged") { chain, _ ->
            val state = (chain.args.firstOrNull() as? Number)?.toInt() ?: return@hookAllAfter
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookAllAfter
            val newOwner = controller.get() !== chain.thisObject
            controller = WeakReference(chain.thisObject)
            if (newOwner || panelState != state) {
                LockClearance.observe(chain.thisObject)
                panelState = state
                guarded(Unit) {
                    reset()
                    if (enabled()) IosNotificationCards.refresh()
                }
            }
        }
    }

    fun configured() = GlassConfig.enabled && GlassConfig.stackNotifications
    fun handlesGestures() = configured() && gesturesInstalled && !failed

    private fun enabled() = !failed && !bouncerShowing && configured() &&
        !DozeTracker.isDozing && (panelState == null || panelState == 1)

    private inline fun <T> guarded(fallback: T, block: () -> T): T {
        if (failed) return fallback
        return try { block() } catch (t: Throwable) {
            failed = true
            runCatching { reset() }
            val host = lastHost?.get()
            if (!recoveryUsed && host?.isAttachedToWindow == true) {
                host.removeCallbacks(resumeVisuals)
                host.postDelayed(resumeVisuals,220L)
            } else HookReporter.broken("$TAG.visual")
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
        val host = stackOwner(row)?.parent as? ViewGroup ?: return
        guarded(Unit) { watch(host) }
    }

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            android.os.Handler(Looper.getMainLooper()).post { refresh() }
            return
        }
        if (!configured() || DozeTracker.isDozing) {
            lastHost?.get()?.removeCallbacks(resumeVisuals)
            failed = false
            recoveryUsed = false
        }
        guarded(Unit) {
            HookReporter.stackSetting(configured())
            if (!enabled()) reset() else lastHost?.get()?.let(::watch)
        }
    }

    private fun clearGesture() {
        tracking = -1L
        trackingSlop = 0f
        ownedDown = -1L
        originX = 0f
        originY = 0f
        tapOnCard = false
        closing = false
    }

    private fun reset() {
        clearGesture()
        val old = session
        session = null
        old?.detach()
    }

    private fun handle(window: View, e: MotionEvent): Dispatch {
        val deck = session ?: return Dispatch.PLATFORM
        val host = deck.host.get() ?: return Dispatch.PLATFORM
        val action = e.actionMasked
        val end = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (action != MotionEvent.ACTION_DOWN) {
            if (ownedDown == e.downTime) {
                if (closing) {
                    if (action == MotionEvent.ACTION_UP && deck.closeAt(e.rawX, e.rawY)) deck.close()
                    if (end) clearGesture()
                    return Dispatch.CONSUME
                }
                if (e.pointerCount != 1 || action == MotionEvent.ACTION_CANCEL ||
                    action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
                    deck.finishPull(true, false)
                } else {
                    deck.drag(e.rawX - originX, e.rawY - originY, e.eventTime)
                    if (end) deck.finishPull(false, tapOnCard)
                }
                if (end) clearGesture()
                return Dispatch.CONSUME
            }
            if (tracking == e.downTime) {
                val decision = if (action == MotionEvent.ACTION_CANCEL || !deck.canInteract(host))
                    StackSwipe.Result.PASS else StackSwipe.decide(e.rawX - originX, e.rawY - originY,
                        trackingSlop, e.eventTime - e.downTime, ViewConfiguration.getLongPressTimeout(),
                        e.pointerCount)
                if (decision == StackSwipe.Result.TAKE) {
                    if (deck.canTake(host, e.rawY-originY)) return Dispatch.HANDOFF
                    // No deck and no verified native target: leave this entire
                    // gesture with Samsung instead of cancelling it later.
                    clearGesture()
                } else if (end || decision == StackSwipe.Result.PASS) clearGesture()
            }
            return Dispatch.PLATFORM
        }
        clearGesture()
        if (!window.hasWindowFocus() || host.rootView !== window.rootView ||
            !deck.canInteract(host)) return Dispatch.PLATFORM
        deck.finishPull(true, false)
        val root = window.rootView
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        val y = e.rawY - location[1]
        val h = root.height.toFloat()
        val d = host.resources.displayMetrics.density
        // A platform DOWN is not a layout change. Keep the deck attached through
        // cancelled unlock swipes and let the existing keyguard hooks end it.
        if (e.pointerCount == 1 && deck.closeAt(e.rawX, e.rawY)) {
            ownedDown = e.downTime
            closing = true
            return Dispatch.CONSUME
        }
        if (!LockscreenGesturePolicy.middle(y, h, d) || e.pointerCount != 1) {
            return Dispatch.PLATFORM
        }
        trackingSlop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
        originX = e.rawX
        originY = e.rawY
        // Never activate a covered row through its pre-fold hit rectangle.
        if (deck.contains(e.rawX, e.rawY) && deck.beginPull(trackingSlop, e.downTime)) {
            ownedDown = e.downTime
            tapOnCard = deck.onFrontCard(e.rawY)
            return Dispatch.CONSUME
        }
        // Outside an actual card, stacking alone must not claim a native
        // unlock gesture. A swipe near the fingerprint area always stays stock.
        if (StackSwipe.trackOutsideCard(y, h,
                ModulePrefs.boolean(PrefKeys.IOS_LOCKSCREEN_GESTURES, false)))
            tracking = e.downTime
        return Dispatch.PLATFORM
    }

    private fun takeOver(event: MotionEvent) {
        val deck = session ?: return
        val group = deck.host.get() ?: return
        if (!enabled() || tracking != event.downTime || !deck.canInteract(group)) return
        tracking = -1L
        ownedDown = event.downTime
        val dx = event.rawX - originX
        val dy = event.rawY - originY
        if (deck.beginMiddle(group, trackingSlop, dy, event.downTime))
            deck.drag(dx, dy, event.eventTime)
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            deck.finishPull(false, false)
            clearGesture()
        }
    }

    fun tilt(row: View): Float = session?.tilt(row) ?: 0f

    fun materialAllowed(row: View): Boolean {
        if (!enabled() || PinKeyMotion.showingPanel()) return false
        val owner = stackOwner(row) ?: return false
        val group = owner.parent as? ViewGroup ?: return false
        return keyguardHost(group) && (row.hasWindowFocus() || session?.kept(owner) == true)
    }

    private class Row(val view: View) {
        private val revealClip = Rect()
        private val readClip = Rect()
        private var lastCut = 0
        private var sampleTime = 0L
        private var sampleTop = Float.NaN
        private var sampleOpen = -1f
        private var lastTop = Float.NaN
        private var lastIndex = -1
        private var painted = false
        var separateBanner = false
        var foldableAtBuild = false
        private var baseY = view.translationY
        var top = view.top + baseY
            private set
        var height = actualHeight()
            private set
        val bottom get() = top + height
        private var baseClip = view.clipBounds
        private var width = view.width
        private fun actualHeight() = ((view.field("mActualHeight") as? Number)?.toInt() ?: view.height)
            .coerceAtMost(view.height)
        private fun currentClip(): Rect? = if (view.getClipBounds(readClip)) readClip else null
        fun hasFullHeight() = baseClip?.let {
            it.top <= 0 && it.bottom >= height && it.left < it.right && it.left < width && it.right > 0
        } ?: true
        var y = baseY
        var clip: Rect? = baseClip

        private var startTop = top

        // Track the native destination without unfolding the stack when
        // Samsung updates translation, height or insets during an arrival.
        fun measure(): Boolean {
            val previous = top
            baseY = StackArrival.baseline(baseY, y, view.translationY)
            top = view.top + baseY
            val h = actualHeight()
            val bounds = currentClip()
            val newClip = bounds != clip && bounds != baseClip
            if (newClip) baseClip = bounds?.let { Rect(it) }
            val changed = previous != top || height != h || width != view.width || newClip
            height = h
            width = view.width
            return changed
        }

        fun safeTransform() = view.translationY.isFinite() && view.scaleX == 1f && view.scaleY == 1f &&
            height > 0 && width > 0 && hasFullHeight()
        fun unchanged() = StackSwipe.known(view.translationY, y, baseY) && safeTransform() &&
            currentClip().let { it == clip || it == baseClip } && view.top + baseY == top &&
            view.width == width && actualHeight() == height
        fun needsReapply() = view.translationY != y || currentClip() != clip

        fun capture() {
            startTop = if (painted) lastTop else top
        }

        fun apply(index: Int, target: Float, open: Float, previousBottom: Float, arrival: Float, moving: Boolean): Float {
            val next = StackArrival.mix(startTop, target, arrival)
            y = next - view.top
            val cut = if (open >= 1f && arrival >= 1f) 0 else StackGeometry.reveal(index, next, previousBottom, height)
            // Taper only the exposed rear strips, preserving native scale and text.
            val inset = StackGeometry.inset(index, width, open)
            clip = if (cut == 0) baseClip else revealClip.apply {
                set(maxOf(inset, baseClip?.left ?: 0), maxOf(cut, baseClip?.top ?: 0),
                    minOf(this@Row.width - inset, baseClip?.right ?: this@Row.width),
                    minOf(this@Row.height, baseClip?.bottom ?: this@Row.height))
            }
            if (view.translationY != y) view.translationY = y
            if (currentClip() != clip) view.clipBounds = clip
            val now = android.os.SystemClock.uptimeMillis()
            val traveled = moving && StackMaterial.resample(now - sampleTime,
                next - sampleTop, view.resources.displayMetrics.density)
            if (StackMaterial.refresh(cut < height, !painted || cut < height && lastCut >= height ||
                    lastIndex != index || traveled, moving,
                    sampleTop != next || sampleOpen != open)) {
                sampleTime = now
                sampleTop = next
                sampleOpen = open
                invalidateMaterial()
            }
            lastCut = cut
            lastTop = next
            lastIndex = index
            painted = true
            return StackMaterial.coveredBottom(index, previousBottom, next + height)
        }

        fun restore() {
            if (!painted) return
            painted = false
            if (view.translationY == y && y != baseY) view.translationY = baseY
            if (currentClip() == clip && clip != baseClip) view.clipBounds = baseClip
            invalidateMaterial()
        }

        // A Samsung row can replace either background on reuse.
        private fun invalidateMaterial() {
            (view.field("mBackgroundNormal") as? View)?.invalidate()
            (view.field("mBackgroundNormalEffect") as? View)?.invalidate()
        }
    }

    private class Session(group: ViewGroup) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        val host = WeakReference(group)
        private val rows = ArrayList<Row>()
        private val hit = Rect()
        private val xy = IntArray(2)
        private val viewport = Rect()
        private val scanner = group.context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        private val clearance = LockClearance(group)
        private val changes = StackArrival()
        private val stability = StackStability()
        private var anchorWindowBottom = 0f
        private var trackedBottom = -1
        private var trackedWidth = -1
        private var shelfShown = false
        fun kept(v: View) = rows.any { it.view === v }
        private var visibleCount = 0
        private var arrival = 1f
        private var arriving: ValueAnimator? = null
        private var foldedBottom = 0f
        private var openOffset = 0f
        private var anchorHostY = 0
        private var anchorScreenHeight = 0
        private var nextRowTop: Float? = null
        private val accessibility = group.context.getSystemService(AccessibilityManager::class.java)
        private val header = StackHeader(group)
        fun closeAt(x: Float, y: Float): Boolean {
            val group = host.get() ?: return false
            if (!expanded) return false
            group.getLocationOnScreen(xy)
            return header.closeAt(x - xy[0], y - xy[1])
        }
        fun close() {
            expanded = false
            settleTo(false)
        }
        fun canOpenList(group: ViewGroup) =
            (group.field("mOwnScrollY") as? Int ?: 0) == 0 && group.field("mIsBeingDragged") != true &&
                lockedShade(group, open = false)
        fun canTake(group: ViewGroup, dy: Float): Boolean {
            if (expanded && (group.field("mOwnScrollY") as? Int ?: 0) > 0) return false
            // A card can finish measuring between DOWN and the first MOVE,
            // after the last pre-draw tried to fold it. Recheck once before
            // cancelling the platform gesture, not on every unowned MOVE.
            val visible = visibleRows(group)
            if (visible == 0) return false
            if (!expanded && rows.isEmpty() && visible >= 2) fold(group)
            return StackSwipe.canHandoff(expanded, dy,
                readyDeck = { dragReady(group) }, nativeList = { canOpenList(group) })
        }
        private var expanded = StackPresentation.OPEN_ON_WAKE
        private var revealUntil = 0L
        private var pendingPull: StackPull? = null
        private val untouched = ArrayList<Row>()
        private var progress = StackPresentation.fraction(expanded)
        private var animation: ValueAnimator? = null
        private var pull: StackPull? = null
        private var anchor = 0f
        private var scheduled = false
        private val settle = Runnable {
            scheduled = false
            if (session === this && enabled()) guarded(Unit) { host.get()?.let { fold(it) } }
        }

        fun attach(group: ViewGroup) {
            group.addOnAttachStateChangeListener(this)
            group.viewTreeObserver.addOnPreDrawListener(this)
            schedule(group)
        }
        private fun schedule(group: ViewGroup) {
            if (!gesturesInstalled || scheduled || rows.isNotEmpty() || !group.isShown) return
            scheduled = true
            val now = SystemClock.uptimeMillis()
            group.postDelayed(settle, when {
                !stability.playEntrance(now) -> 32L
                revealUntil > now -> 55L
                else -> 130L
            })
        }
        fun detach() {
            val group = host.get()
            group?.removeCallbacks(settle)
            group?.removeOnAttachStateChangeListener(this)
            group?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            group?.let(IosNotificationCards::releaseStack)
            restore()
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            if (session === this) guarded(Unit) { reset() }
        }

        fun canInteract(group: ViewGroup) = group.hasWindowFocus() && canDisplay(group)

        private fun canDisplay(group: ViewGroup): Boolean =
            group.isAttachedToWindow && group.isShown &&
                group.windowVisibility == View.VISIBLE && !PinKeyMotion.showingPanel() &&
                group.display?.displayId == 0 && group.rootView.height > group.rootView.width &&
                keyguardHost(group) &&
                group.field("mPulsing") != true && group.field("mQsExpanded") != true &&
                accessibility?.isTouchExplorationEnabled != true

        private fun suitable(group: ViewGroup): Boolean =
            enabled() && canDisplay(group) && group.alpha > .01f &&
                group.field("mIsBeingDragged") != true &&
                (group.field("mSwipeHelper").field("mIsSwiping") ?: group.field("mSwipingInProgress")) != true &&
                StackStability.allowLayout(group.hasWindowFocus(), rows.isNotEmpty(),
                    group.field("mIsInsetAnimationRunning") == true)

        // build, beginPull and onPreDraw have already verified suitable(group)
        // for these native children. Requiring a second, row-private keyguard
        // flag here dropped every card on panel-state-only One UI builds.
        private fun eligible(v: View) =
            v.alpha > .01f &&
            v.width > 0 && v.height > 0 && (expanded || !v.isPressed || kept(v)) &&
            abs(v.translationX) < 1f && v.scaleY == 1f &&
            v.field("mDrawingAppearAnimation") != true && v.field("mExpandAnimationRunning") != true &&
            v.field("mShowNoBackground") != true && v.call("isPinned") != true &&
            !IosNotificationCards.headsUp(v) && v.call("isHeadsUpAnimatingAway") != true &&
            StackPresentation.independent(v.call("isChildInGroup") == true,
                (v.field("mIsSummaryWithChildren") ?: v.call("isSummaryWithChildren")) == true,
                v.call("isGroupExpanded") == true) &&
            v.call("isGroupExpansionChanging") != true &&
            ((v.field("mClipTopAmount") as? Number)?.toInt() ?: 0) == 0 &&
            ((v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0) == 0

        private fun foldable(row: Row, group: ViewGroup) =
            row.height > 0 && row.top >= 0f && row.bottom <= group.height &&
                row.safeTransform() && eligible(row.view)

        private fun fold(group: ViewGroup) {
            if (rows.isNotEmpty()) return
            build(group, StackPresentation.fraction(expanded))
            if (rows.isNotEmpty() && revealUntil > SystemClock.uptimeMillis()) {
                revealUntil = 0L
                settleTo(true)
            }
        }

        private fun entering(v: View) = v.field("mDrawingAppearAnimation") == true ||
            v.call("isPinned") == true || IosNotificationCards.headsUp(v) ||
            v.call("isHeadsUpAnimatingAway") == true

        private fun build(group: ViewGroup, initial: Float, previousFront: Float = 0f): Boolean {
            if (!suitable(group)) return false
            val all = ArrayList<Row>()
            val banners = ArrayList<Row>()
            val d = group.resources.displayMetrics.density
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (!visibleRow(child)) continue
                val row = rows.firstOrNull { it.view === child } ?: Row(child)
                row.separateBanner = false
                if (previousFront > 0f && StackPlacement.separateBanner(
                        entering(child), row.top, row.height, previousFront, d)) {
                    row.separateBanner = true
                    banners.add(row)
                } else all.add(row)
            }
            if (all.size < 2) return false
            all.sortBy { it.top }
            val run = StackGeometry.stableRun(all.map { row ->
                row.foldableAtBuild = foldable(row, group)
                StackGeometry.Slot(row.top, row.bottom, row.foldableAtBuild)
            }, d)
            if (run.isEmpty()) return false
            val candidates = all.subList(run.first, run.last + 1)
            val next = all.getOrNull(run.last+1)?.top
            val placement = placement(group, candidates, next) ?: return false
            // A new native row can momentarily look like a section boundary
            // halfway up the screen. Don't lift the existing deck to meet it.
            if (previousFront > 0f && next != null && rows.size == candidates.size &&
                rows.indices.all { rows[it] === candidates[it] } &&
                anchorWindowBottom - (placement.bottom + anchorHostY) > 72f*d &&
                retainFold(group,true)) return true
            if (banners.any { !StackPlacement.separateBanner(true, it.top, it.height, placement.front, d) })
                return false

            // Validate a complete replacement before releasing anything.
            // Retained native views never return to their old list positions.
            val retained = rows.any { it in candidates }
            val same = rows.size == candidates.size && rows.indices.all { rows[it] === candidates[it] }
            val animate = StackContinuity.animate(rows.size, candidates.size, retained,
                initial == 0f && !expanded && pull == null && animation == null && ValueAnimator.areAnimatorsEnabled() &&
                    (rows.isNotEmpty() || stability.playEntrance(SystemClock.uptimeMillis())))
            if (animate) candidates.forEach { it.capture() }
            if (!same || animate) stopArrival()
            for (row in rows) if (row !in candidates) row.restore()
            rows.clear()
            untouched.clear()
            untouched.addAll(banners)
            applyPlacement(placement)
            nextRowTop = next
            all.forEachIndexed { i, row -> if (i !in run) untouched.add(row) }
            rows.addAll(candidates)
            progress = initial
            stability.committed()
            changes.reset()
            if (animate) startArrival(group)
            layout(group)
            return true
        }

        private fun stopArrival() {
            val old = arriving
            arriving = null
            arrival = 1f
            old?.cancel()
        }

        private fun startArrival(group: ViewGroup) {
            val next = ValueAnimator.ofFloat(0f, 1f)
            arriving = next
            arrival = 0f
            next.duration = StackArrival.DURATION_MS
            next.interpolator = LinearInterpolator()
            next.addUpdateListener {
                if (arriving === next) {
                    arrival = NotificationSpring.progress(it.animatedFraction)
                    group.postInvalidateOnAnimation()
                }
            }
            next.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (arriving !== animation) return
                    arriving = null
                    arrival = 1f
                    guarded(Unit) { layout(group) }
                }
            })
            next.start()
        }

        private fun hostPosition(group: ViewGroup): Int {
            group.rootView.getLocationOnScreen(xy)
            val windowY = xy[1]
            group.getLocationOnScreen(xy)
            return xy[1] - windowY
        }

        private var shelf: View? = null
        private var nativeShelfY = 0f
        private var assignedShelfY = Float.NaN
        private var shelfLimit = 0f

        private fun releaseShelf() {
            shelf?.let { if (it.translationY == assignedShelfY) it.translationY = nativeShelfY }
            shelf = null
            assignedShelfY = Float.NaN
        }

        private fun followShelf(bottom: Float, d: Float) {
            val v = shelf ?: return
            if (v.parent !== host.get() || !v.isShown) { releaseShelf(); return }
            nativeShelfY = StackArrival.baseline(nativeShelfY, assignedShelfY, v.translationY)
            val shift = StackContinuity.shift(bottom, v.top + nativeShelfY, v.height, shelfLimit, d)
            assignedShelfY = nativeShelfY + shift
            if (v.translationY != assignedShelfY) v.translationY = assignedShelfY
        }

        private fun placement(group: ViewGroup, items: List<Row>, next: Float?): StackPlacement? {
            if (items.size < 2 || !group.getLocalVisibleRect(viewport)) return null
            anchorHostY = hostPosition(group)
            anchorScreenHeight = group.rootView.height
            val d = group.resources.displayMetrics.density
            val option = LockClearance.fingerprintOption()
            val limit = StackPlacement.clearance(anchorScreenHeight, d, clearance.sensorTop(group.rootView, option),
                (option ?: scanner) && Build.MODEL.startsWith("SM-S911"))
            val icons = (group.field("mShelf") as? View)?.takeIf {
                next == null && it.parent === group && it.isShown && it.height > 0 && it.translationY.isFinite()
            }
            if (icons !== shelf) releaseShelf()
            val viewportEnd = minOf(group.height, viewport.bottom)
            trackedWidth = group.width
            trackedBottom = viewportEnd
            shelfShown = icons != null && icons.alpha > .01f
            shelfLimit = minOf(viewportEnd, limit - anchorHostY).toFloat()
            var reserve = 0
            if (icons != null) {
                nativeShelfY = StackArrival.baseline(nativeShelfY, assignedShelfY, icons.translationY)
                // The shelf is shifted to follow the deck. Reserving the entire
                // native whitespace a second time can put the anchor above row 1.
                reserve = if (icons.alpha > .01f)
                    StackContinuity.reserve(items.last().bottom, icons.top + nativeShelfY, icons.height, d)
                        .coerceAtMost(icons.height + kotlin.math.ceil(5*d).toInt()) else 0
                if (reserve > 0) shelf = icons else releaseShelf()
            }
            return StackPlacement.fit(anchorScreenHeight, anchorHostY, viewportEnd - reserve,
                limit - reserve, items.first().top, items.first().height, items.last().bottom, items.size, next, d)
        }

        private fun applyPlacement(p: StackPlacement) {
            anchor = p.front
            foldedBottom = p.bottom
            openOffset = p.offset
            anchorWindowBottom = foldedBottom + anchorHostY
        }

        private var lastLayoutProgress = Float.NaN
        private var lastLayoutArrival = Float.NaN
        private var lastLayoutMotion = false
        private fun materialMoving() = arriving != null || animation != null || pull?.moved == true

        private fun layout(group: ViewGroup) {
            val moving = materialMoving()
            lastLayoutProgress = progress
            lastLayoutArrival = arrival
            lastLayoutMotion = moving
            val d = group.resources.displayMetrics.density
            var previousBottom = 0f
            for ((i, row) in rows.withIndex()) {
                val y = StackGeometry.top(i, rows.first().height.toFloat(), row.height.toFloat(),
                    anchor, row.top + openOffset, d, progress)
                previousBottom = row.apply(i, y, progress, previousBottom, arrival, moving)
            }
            if (progress >= 1f && openOffset == 0f) {
                shelf?.let { if (it.translationY == assignedShelfY) it.translationY = nativeShelfY }
                assignedShelfY = Float.NaN
            } else followShelf(previousBottom, d)
            hit.set(rows.minOf { it.view.left }, (rows.first().view.top + rows.first().y).toInt(),
                rows.maxOf { it.view.right }, (rows.last().view.top + rows.last().y + rows.last().height).toInt())
            // The header must never cover an unrelated native notification.
            if (untouched.any { it.bottom > hit.top - 52f*d && it.top < hit.top })
                header.reset(group)
            else header.update(group, hit, progress)
        }

        fun contains(x: Float, y: Float): Boolean {
            if (expanded || rows.isEmpty()) return false
            val group = host.get() ?: return false
            // The parent can move without a row layout, e.g. clock repositioning.
            group.getLocationOnScreen(xy)
            return hit.contains(x.toInt() - xy[0], y.toInt() - xy[1])
        }

        fun onFrontCard(y: Float): Boolean {
            val row = rows.firstOrNull() ?: return false
            val group = host.get() ?: return false
            group.getLocationOnScreen(xy)
            return y - xy[1] in (row.view.top + row.y)..foldedBottom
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
                if (dy <= 0f) {
                    if (!canOpenList(group)) return false
                    pendingPull = StackPull(0f, group.resources.displayMetrics.density, slop,
                        112f * group.resources.displayMetrics.density, downTime)
                    return true
                }
                expanded = false
                if (rows.isEmpty()) build(group, 1f)
                if (rows.isEmpty()) { expanded = true; return false }
                if (beginPull(slop, downTime)) return true
                restore()
                expanded = true
                return false
            }
            revealUntil = 0L
            if (rows.isEmpty()) build(group, 0f)
            if (beginPull(slop, downTime)) return true
            // Samsung can still be measuring, redacting or animating a row
            // during this swipe. Queue only a short-lived visual intention.
            val d = group.resources.displayMetrics.density
            pendingPull = StackPull(0f, d, slop, 116f*d, downTime, openDownward = true)
            return true
        }

        private fun dragReady(group: ViewGroup): Boolean =
            rows.isNotEmpty() && suitable(group) && rows.all {
                it.view.parent === group && it.unchanged() && eligible(it.view)
            }

        fun beginPull(slop: Float, downTime: Long): Boolean {
            if (pull != null) return true
            if (expanded || rows.isEmpty()) return false
            val group = host.get() ?: return false
            if (!dragReady(group)) return false
            stopAnimation()
            // Finish settling the arrival from the current pose while the
            // gesture controls the open fraction.
            val d = group.resources.displayMetrics.density
            pendingPull = null
            pull = StackPull(progress, d, slop, anchor - rows.first().top - openOffset, downTime, openDownward = true)
            return true
        }

        fun drag(dx: Float, dy: Float, time: Long) {
            val current = pull
            if (current == null) {
                pendingPull?.move(dx, dy, time)
                return
            }
            val next = current.move(dx, dy, time)
            if (progress != next || materialMoving() != lastLayoutMotion) {
                progress = next
                host.get()?.postInvalidateOnAnimation()
            }
        }

        fun finishPull(cancelled: Boolean, tap: Boolean) {
            val delayed = pendingPull
            pendingPull = null
            if (delayed != null && delayed.finish(cancelled, false)) {
                revealUntil = SystemClock.uptimeMillis() + 850L
                val group = host.get() ?: return
                if (expanded) { revealUntil = 0L; showList(group) }
                else if (rows.isNotEmpty()) { revealUntil = 0L; settleTo(true) }
                else if (showList(group)) revealUntil = 0L
                else schedule(group)
            }
            val current = pull ?: return
            pull = null
            settleTo(current.finish(cancelled, tap))
        }

        private fun settleTo(open: Boolean) {
            if (rows.isEmpty()) return
            stopAnimation()
            val from = progress
            val target = if (open) 1f else 0f
            fun complete() {
                progress = target
                expanded = open
                host.get()?.let { layout(it) }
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

        private fun restore() {
            pull = null
            stopAnimation()
            releaseRows()
        }

        // Do not cancel a user's pull or reset the spring when the list
        // changes. Restore and lay out the new set before the same frame.
        private fun releaseRows() {
            header.reset(host.get())
            releaseShelf()
            untouched.clear()
            stopArrival()
            changes.reset()
            nextRowTop = null
            if (rows.isNotEmpty()) stability.released(SystemClock.uptimeMillis())
            for (row in rows) runCatching { row.restore() }
            rows.clear()
            hit.setEmpty()
        }

        // A temporary overlap in the *unfolded* Samsung list can make stableRun
        // empty even while the on-screen cards are safe. Keep only the real,
        // measured views already in this group. No stale card is cloned.
        private fun retainFold(group: ViewGroup, folded: Boolean): Boolean {
            if (!folded || rows.size < 2 || !suitable(group) || !group.getLocalVisibleRect(viewport)) return false
            val d = group.resources.displayMetrics.density
            val hostY = hostPosition(group)
            val bottom = anchorWindowBottom - hostY
            val front = StackStability.front(bottom,rows.first().height,
                StackGeometry.depth(rows.lastIndex),StackGeometry.STEP_DP*d)
            if (front < viewport.top || bottom > minOf(group.height,viewport.bottom) ||
                rows.any { it.view.parent !== group || !visibleRow(it.view) || !it.view.isShown ||
                    !it.safeTransform() || !eligible(it.view) }) return false
            val option = LockClearance.fingerprintOption()
            val limit = StackPlacement.clearance(group.rootView.height,d,
                clearance.sensorTop(group.rootView,option),(option ?: scanner) && Build.MODEL.startsWith("SM-S911"))
            if (anchorWindowBottom > limit || group.rootView.height != anchorScreenHeight) return false
            for (i in 0 until group.childCount) {
                val v = group.getChildAt(i)
                if (!visibleRow(v) || kept(v)) continue
                val h = ((v.field("mActualHeight") as? Number)?.toInt() ?: v.height).coerceAtMost(v.height)
                if (!StackStability.separated(front,bottom,v.y,h,d)) return false
            }
            if (!stability.keep(SystemClock.uptimeMillis(),folded,group === host.get(),true)) return false
            stopArrival()
            foldedBottom = bottom
            anchor = front
            layout(group)
            group.postInvalidateDelayed(32L)
            return true
        }

        override fun onPreDraw(): Boolean {
            guarded(Unit) {
                val group = host.get() ?: return@guarded
                if (!enabled()) { reset(); return@guarded }
                // Some One UI versions re-show this same host without a
                // fresh layout or a new row background display list.
                if (!group.isShown || group.windowVisibility != View.VISIBLE ||
                    PinKeyMotion.showingPanel()) {
                    clearGesture()
                    revealUntil = 0L
                    pendingPull = null
                    if (rows.isNotEmpty()) restore()
                    IosNotificationCards.releaseStack(group)
                    expanded = StackPresentation.OPEN_ON_WAKE
                    return@guarded
                }
                if (!group.hasWindowFocus()) {
                    // A heads-up window or a focus transfer must not replay
                    // the original arrival. End any gesture without taking input.
                    clearGesture()
                    pendingPull = null
                    revealUntil = 0L
                    if (pull != null) finishPull(true, false)
                }
                if (keyguardHost(group)) IosNotificationCards.prepareStack(group)
                else IosNotificationCards.releaseStack(group)
                // Keep the glass on Samsung variants where dispatch is
                // inherited. Without the matching gesture hook leave every
                // row, shelf and header under One UI's control.
                if (!gesturesInstalled) return@guarded
                val before = visibleCount
                val count = visibleRows(group)
                visibleCount = count
                if (rows.isEmpty()) {
                    if (count < 2) expanded = StackPresentation.OPEN_ON_WAKE
                    // Retry unsettled layouts on the scheduled pass, not
                    // on every draw while the native list is being laid out.
                    if (count >= 2 && (before != count || !scheduled ||
                            !stability.playEntrance(SystemClock.uptimeMillis()))) {
                        if (scheduled) { group.removeCallbacks(settle); scheduled = false }
                        fold(group)
                        if (rows.isEmpty()) schedule(group)
                    }
                    return@guarded
                }
                if (!suitable(group)) {
                    restore()
                    schedule(group)
                    return@guarded
                }
                val folded = progress == 0f && !expanded && animation == null && pull == null
                val previousFront = if (folded) anchor else 0f
                val transient = group.field("mAnimationRunning") == true
                val icons = group.field("mShelf") as? View
                val hasShelf = nextRowTop == null && icons != null && icons.isShown && icons.parent === group &&
                    icons.alpha > .01f && icons.height > 0 && icons.translationY.isFinite()
                val moved = anchorScreenHeight != group.rootView.height || anchorHostY != hostPosition(group) ||
                    trackedWidth != group.width || hasShelf != shelfShown ||
                    (group.getLocalVisibleRect(viewport) && trackedBottom != minOf(group.height,viewport.bottom))
                var changed = count != before
                var safe = true
                var applyAgain = shelf?.let {
                    assignedShelfY.isFinite() && it.translationY != assignedShelfY || !it.isShown
                } == true
                for (row in rows) {
                    val v = row.view
                    if (v.parent !== group || !visibleRow(v) || !v.isShown) {
                        safe = false
                        continue
                    }
                    if (row.measure()) changed = true
                    if (!row.safeTransform() || !eligible(v)) safe = false
                    if (row.needsReapply()) applyAgain = true
                }
                // A banner may cross the original list without intersecting
                // the visible deck. Never fold or obscure the banner itself.
                var bannerMoving = false
                val d = group.resources.displayMetrics.density
                for (item in untouched) {
                    val v = item.view
                    if (v.parent !== group || !visibleRow(v) || !v.isShown) {
                        safe = false
                        continue
                    }
                    if (item.measure()) changed = true
                    if (item.separateBanner) {
                        if (!StackPlacement.separateBanner(entering(v), item.top, item.height, previousFront, d))
                            safe = false
                    } else if (item.foldableAtBuild != foldable(item, group)) safe = false
                }
                val tracked = rows.size + untouched.size
                if (count != tracked) {
                    if (!folded || count < tracked) safe = false
                    else for (i in 0 until group.childCount) {
                        val v = group.getChildAt(i)
                        if (!visibleRow(v) || rows.any { it.view === v } || untouched.any { it.view === v }) continue
                        val h = ((v.field("mActualHeight") as? Number)?.toInt() ?: v.height).coerceAtMost(v.height)
                        if (h > 0 && !StackPlacement.separateBanner(true, v.y, h, minOf(anchor, hit.top.toFloat()), d))
                            safe = false
                        if (entering(v)) bannerMoving = true
                    }
                }
                val moving = transient || bannerMoving
                val dirty = changed || count != tracked || !safe
                val action = changes.decide(SystemClock.uptimeMillis(), changed, moving && (dirty || changes.pending),
                    safe && (folded || !dirty))
                if (action == StackArrival.Action.COMMIT || stability.retrying) {
                    if (!build(group, progress, previousFront)) {
                        if (retainFold(group,folded)) return@guarded
                        restore()
                        if (count < 2) expanded = StackPresentation.OPEN_ON_WAKE
                        schedule(group)
                    }
                    return@guarded
                }
                if (action == StackArrival.Action.HOLD) {
                    // The last moving banner may stop invalidating the host
                    // before the quiet interval passes.
                    if (!moving) group.postInvalidateOnAnimation()
                    else if (!changed) group.postInvalidateDelayed(64L)
                }
                if (moved) {
                    val result = placement(group, rows, nextRowTop)
                    if (result == null) {
                        if (retainFold(group,folded)) return@guarded
                        restore()
                        schedule(group)
                        return@guarded
                    }
                    applyPlacement(result)
                } else if (changed && folded) {
                    anchor = StackStability.front(foldedBottom,rows.first().height,
                        StackGeometry.depth(rows.lastIndex),StackGeometry.STEP_DP*d)
                }
                if (moved || applyAgain || changed || progress != lastLayoutProgress ||
                    arrival != lastLayoutArrival || materialMoving() != lastLayoutMotion)
                    layout(group)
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
