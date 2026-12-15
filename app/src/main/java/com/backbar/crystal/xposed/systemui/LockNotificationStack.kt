package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.notifications.StackGeometry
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
    private var ownedDown = -1L
    private var panelState: Int? = null
    private var bouncerShowing = false
    private var failed = false

    fun install(): Int {
        val root = HookEnv.findClass(ROOT) ?: return 0
        val parent = HookEnv.findClass(STACK) ?: return 0
        val row = HookEnv.findClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow") ?: return 0
        val touch = root.findMethod("dispatchTouchEvent") {
            it.declaringClass == root && it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java)) &&
                it.returnType == Boolean::class.javaPrimitiveType
        } ?: return 0
        touch.intercept { chain ->
            val event = chain.args.firstOrNull() as? MotionEvent
            val window = chain.thisObject as? View
            if (event != null && window != null && Looper.myLooper() == Looper.getMainLooper() &&
                guarded(false) { handle(window, event) }) true else chain.proceed()
        } ?: return 0
        parentType = parent
        rowType = row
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
        return 1 + bouncerHooks + panel.hookAllAfter("onBarStateChanged") { chain, _ ->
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

    private fun enabled() = !failed && !bouncerShowing && GlassConfig.enabled && GlassConfig.iosNotificationCenter &&
        GlassConfig.stackNotifications && !DozeTracker.isDozing && (panelState == null || panelState == 1)

    private inline fun <T> guarded(fallback: T, block: () -> T): T {
        if (failed) return fallback
        return try { block() } catch (t: Throwable) {
            failed = true
            runCatching { reset() }
            Guard.fail(TAG, t)
            fallback
        }
    }

    fun observe(row: View) {
        if (!enabled() || parentType == null) return
        val host = row.parent as? ViewGroup ?: return
        if (session?.host?.get() === host || parentType?.isInstance(host) != true) return
        guarded(Unit) {
            reset()
            session = Session(host).also { it.attach(host) }
        }
    }

    fun refresh() {
        if (!enabled()) guarded(Unit) { reset() }
    }

    private fun reset() {
        val old = session
        session = null
        old?.detach()
    }

    private fun handle(window: View, e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN) {
            if (ownedDown < 0 || ownedDown != e.downTime) return false
            if (e.actionMasked == MotionEvent.ACTION_CANCEL || e.actionMasked == MotionEvent.ACTION_UP) ownedDown = -1L
            return true
        }
        ownedDown = -1L
        val deck = session ?: return false
        val host = deck.host.get() ?: return false
        if (!enabled() || !host.isShown || !window.hasWindowFocus() || host.rootView !== window.rootView) {
            reset()
            return false
        }
        // The original row area must also expand the stack on first touch.
        // Otherwise Samsung could activate a row hidden by the fold.
        if (deck.contains(e.rawX, e.rawY)) {
            ownedDown = e.downTime
            deck.expand()
            return true
        }
        deck.releaseForGesture()
        return false
    }

    private class Row(val view: View) {
        val baseY = view.translationY
        val top = view.top + baseY
        val height = ((view.field("mActualHeight") as? Number)?.toInt() ?: view.height)
            .coerceAtMost(view.height)
        val bottom = top + height
        val baseClip = view.clipBounds
        var y = baseY
        var scale = 1f
        var clip: Rect? = baseClip

        fun unchanged() = view.translationY == y && view.scaleX == scale && view.clipBounds == clip &&
            view.top + baseY == top && view.height >= height &&
            ((view.field("mActualHeight") as? Number)?.toInt() ?: view.height).coerceAtMost(view.height) == height

        fun apply(index: Int, next: Float, open: Float, previousBottom: Float) {
            y = next - view.top
            scale = StackGeometry.scale(index, open)
            val cut = StackGeometry.reveal(index, next, previousBottom, height)
            clip = if (cut == 0) baseClip else Rect(0, cut, view.width, height)
            if (view.translationY != y) view.translationY = y
            if (view.scaleX != scale) view.scaleX = scale
            if (view.clipBounds != clip) view.clipBounds = clip
        }

        fun restore() {
            if (view.translationY == y && y != baseY) view.translationY = baseY
            if (view.scaleX == scale && scale != 1f) view.scaleX = 1f
            if (view.clipBounds == clip && clip != baseClip) view.clipBounds = baseClip
        }
    }

    private class Session(group: ViewGroup) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        val host = WeakReference(group)
        private val rows = ArrayList<Row>()
        private val hit = Rect()
        private val xy = IntArray(2)
        private val accessibility = group.context.getSystemService(AccessibilityManager::class.java)
        private var expanded = false
        private var progress = 0f
        private var animation: ValueAnimator? = null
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
            if (scheduled || expanded || rows.isNotEmpty()) return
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

        private fun suitable(group: ViewGroup): Boolean =
            enabled() && group.isAttachedToWindow && group.hasWindowFocus() && group.isShown && group.alpha > .99f &&
                group.display?.displayId == 0 && group.rootView.height > group.rootView.width &&
                group.field("mIsBeingDragged") != true && group.field("mSwipingInProgress") != true &&
                group.field("mAnimationRunning") != true && group.field("mPulsing") != true &&
                group.field("mQsExpanded") != true && accessibility?.isTouchExplorationEnabled != true

        private fun eligible(v: View) =
            (v.field("mOnKeyguard") ?: v.field("mBackgroundNormal").field("mOnKeyguard")) == true &&
            v.alpha > .99f &&
            v.width > 0 && v.height > 0 && !v.isPressed && abs(v.translationX) < 1f && v.scaleY == 1f &&
            v.field("mDrawingAppearAnimation") != true && v.field("mExpandAnimationRunning") != true &&
            v.field("mShowNoBackground") != true && v.call("isPinned") != true &&
            v.call("isHeadsUp") != true && v.call("isHeadsUpAnimatingAway") != true &&
            v.call("isChildInGroup") != true && v.call("isGroupExpanded") != true &&
            v.call("isGroupExpansionChanging") != true &&
            ((v.field("mClipTopAmount") as? Number)?.toInt() ?: 0) == 0 &&
            ((v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0) == 0

        private fun fold(group: ViewGroup) {
            if (expanded || rows.isNotEmpty() || !suitable(group)) return
            val candidates = ArrayList<Row>()
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (rowType?.isInstance(child) != true || child.visibility != View.VISIBLE || child.alpha <= 0f) continue
                if (!eligible(child) || child.scaleX != 1f) return
                val row = Row(child)
                if (row.height <= 0 || !row.top.isFinite() || row.top < 0f || row.bottom > group.height) return
                // ExpandableView can install a full-width clip for its actual
                // height. Preserve it and reject partially obscured content.
                if (row.baseClip?.contains(0, 0, child.width, row.height) == false) return
                candidates.add(row)
            }
            if (candidates.size !in 2..12) return
            candidates.sortBy { it.top }
            val d = group.resources.displayMetrics.density
            for (i in 1 until candidates.size) {
                val gap = candidates[i].top - candidates[i-1].bottom
                if (gap !in -1f..(24f * d)) return
            }
            val target = candidates.last().bottom - candidates.first().height -
                StackGeometry.depth(candidates.lastIndex) * StackGeometry.STEP_DP * d
            if (target < candidates.first().top) return
            anchor = target
            rows.addAll(candidates)
            progress = 0f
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
        }

        fun contains(x: Float, y: Float): Boolean {
            if (rows.isEmpty()) return false
            val group = host.get() ?: return false
            // The parent can move without a row layout, e.g. clock repositioning.
            group.getLocationOnScreen(xy)
            return hit.contains(x.toInt() - xy[0], y.toInt() - xy[1])
        }

        fun expand() {
            if (expanded) return
            expanded = true
            if (!ValueAnimator.areAnimatorsEnabled()) { restore(); return }
            animation = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320L
                interpolator = LinearInterpolator()
                addUpdateListener {
                    guarded(Unit) {
                        progress = NotificationSpring.progress(it.animatedFraction)
                        host.get()?.postInvalidateOnAnimation()
                    }
                }
                start()
            }
        }

        fun releaseForGesture() {
            if (rows.isNotEmpty() || scheduled) expanded = true
            host.get()?.removeCallbacks(settle)
            scheduled = false
            restore()
        }

        private fun restore() {
            animation?.cancel()
            animation = null
            for (row in rows) runCatching { row.restore() }
            rows.clear()
            hit.setEmpty()
        }

        override fun onPreDraw(): Boolean {
            guarded(Unit) {
                val group = host.get() ?: return@guarded
                if (!enabled() || !group.isShown) { reset(); return@guarded }
                if (rows.isEmpty()) { schedule(group); return@guarded }
                if (progress >= 1f || !suitable(group) || rows.any {
                        it.view.parent !== group || !it.view.isShown || !it.unchanged() || !eligible(it.view)
                    }) {
                    releaseForGesture()
                    return@guarded
                }
                var visible = 0
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    if (rowType?.isInstance(child) == true && child.visibility == View.VISIBLE && child.alpha > 0f) visible++
                }
                if (visible != rows.size) { restore(); schedule(group) }
                else if (animation != null) layout(group)
            }
            return true
        }
    }
}
