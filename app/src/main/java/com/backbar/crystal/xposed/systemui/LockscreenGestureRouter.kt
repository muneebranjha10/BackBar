package com.backbar.crystal.xposed.systemui

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Samsung adapter: only the native KeyguardTouchAnimator path called by
 * NotificationPanelViewController.TouchHandler. Never invokes unlock or changes
 * keyguard state, credentials, biometric handling or notification privacy.
 */
internal object LockscreenGestureRouter {
    private const val PANEL = "com.android.systemui.shade.NotificationPanelViewController"
    private const val ANIMATOR = "com.android.systemui.keyguard.animator.KeyguardTouchAnimator"
    private val currentPanel = ThreadLocal<Any>()
    private data class Start(val panel: WeakReference<Any>, val x: Float, val y: Float,
        val top: Float, val height: Float, val density: Float, val slop: Float, val pointerId: Int,
        var pulling: Boolean = false)
    private val starts = WeakHashMap<Any, Start>()
    private var installed = false

    fun active() = installed && GlassConfig.enabled &&
        ModulePrefs.boolean(PrefKeys.IOS_LOCKSCREEN_GESTURES, false) && !DozeTracker.isDozing

    private fun abandon(owner: Any) {
        if (starts.remove(owner)?.pulling == true) LockNotificationStack.finishMiddle(true)
    }

    fun install(): Int {
        val panelClass = HookEnv.findClass(PANEL) ?: return 0
        val handlerClass = HookEnv.findClass(PANEL + "\$TouchHandler") ?: return 0
        val animatorClass = HookEnv.findClass(ANIMATOR) ?: return 0
        val showShade = panelClass.findMethod("goToLockedShade") {
            it.parameterCount == 0 && it.returnType == Void.TYPE
        } ?: return 0
        val handler = handlerClass.findMethod("onTouchEvent") {
            it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java)) &&
                it.returnType == Boolean::class.javaPrimitiveType
        } ?: return 0
        val animator = animatorClass.findMethod("onTouchEvent") {
            it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java)) &&
                it.returnType == Boolean::class.javaPrimitiveType
        } ?: return 0

        val contextHook = handler.intercept { chain ->
            val previous = currentPanel.get()
            val panel = chain.thisObject.field("this\$0")
            if (panel != null) currentPanel.set(panel) else currentPanel.remove()
            try { chain.proceed() }
            finally {
                if (previous != null) currentPanel.set(previous) else currentPanel.remove()
            }
        } ?: return 0
        val gestureHook = animator.intercept { chain ->
            val owner = chain.thisObject ?: return@intercept chain.proceed()
            val event = chain.args.firstOrNull() as? MotionEvent ?: return@intercept chain.proceed()
            if (Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
            val panel = currentPanel.get()
            if (!installed || panel == null || panel.field("mKeyguardTouchAnimator") !== owner ||
                !eligible(panel, owner)) {
                abandon(owner)
                return@intercept chain.proceed()
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    abandon(owner)
                    val view = panel.field("mView") as? View
                    if (view != null && view.isAttachedToWindow && event.pointerCount == 1) {
                        val root = view.rootView
                        val location = IntArray(2)
                        root.getLocationOnScreen(location)
                        val top = location[1].toFloat()
                        val height = root.height.toFloat()
                        val density = view.resources.displayMetrics.density
                        if (root.height > root.width && root.display?.displayId == 0 &&
                            root.hasWindowFocus() && view.context.getSystemService(
                                AccessibilityManager::class.java)?.isTouchExplorationEnabled != true &&
                            LockscreenGesturePolicy.middle(event.rawY - top, height, density)) {
                            starts[owner] = Start(WeakReference(panel), event.rawX, event.rawY,
                                top, height, density, ViewConfiguration.get(view.context).scaledTouchSlop.toFloat(),
                                event.getPointerId(0))
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN,
                MotionEvent.ACTION_POINTER_UP -> abandon(owner)
                MotionEvent.ACTION_MOVE -> {
                    val start = starts[owner]
                    if (start != null && start.panel.get() === panel && event.pointerCount == 1 &&
                        event.getPointerId(0) == start.pointerId && owner.field("isMultiTouch") == false &&
                        owner.field("isDraggingDownStarted") == false && owner.field("isUnlockExecuted") == false) {
                        val dx = event.rawX - start.x
                        val dy = event.rawY - start.y
                        if (start.pulling) {
                            LockNotificationStack.updateMiddle(dx, dy, event.eventTime)
                            return@intercept true
                        }
                        if (kotlin.math.abs(dy) > maxOf(start.slop, kotlin.math.abs(dx))) {
                            // Once the deck owns a vertical drag, don't also move
                            // the lock screen. Finish Samsung's DOWN with CANCEL.
                            if (LockNotificationStack.pullFromMiddle(dx, dy, event.eventTime,
                                    start.slop, event.downTime)) {
                                start.pulling = true
                                return@intercept true
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val start = starts.remove(owner)
                    if (start?.pulling == true) {
                        val valid = start.panel.get() === panel && event.pointerCount == 1 &&
                            event.getPointerId(0) == start.pointerId
                        if (valid) LockNotificationStack.updateMiddle(event.rawX - start.x,
                            event.rawY - start.y, event.eventTime)
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        try {
                            chain.proceedWithArgs { it[0] = cancel }
                        } finally {
                            cancel.recycle()
                            LockNotificationStack.finishMiddle(!valid)
                        }
                        return@intercept true
                    }
                    if (start != null && start.panel.get() === panel && event.pointerCount == 1 &&
                        event.getPointerId(0) == start.pointerId && owner.field("isUnlockExecuted") == false &&
                        owner.field("isMultiTouch") == false && owner.field("isDraggingDownStarted") == false) {
                        val route = LockscreenGesturePolicy.route(start.y - start.top, start.height,
                            event.rawX - start.x, event.rawY - start.y, start.density, start.slop)
                        if (route != LockscreenGesturePolicy.Route.STOCK) {
                            // Finish the original gesture through its normal cancel path.
                            val cancel = MotionEvent.obtain(event)
                            cancel.action = MotionEvent.ACTION_CANCEL
                            try {
                                chain.proceedWithArgs { it[0] = cancel }
                            } finally { cancel.recycle() }
                            if (route == LockscreenGesturePolicy.Route.COLLAPSE)
                                LockNotificationStack.collapse()
                            if (route == LockscreenGesturePolicy.Route.NOTIFICATIONS &&
                                !LockNotificationStack.reveal()) {
                                val view = panel.field("mView") as? View
                                view?.post {
                                    if (view.isAttachedToWindow && eligible(panel, owner) &&
                                        !LockNotificationStack.reveal()) {
                                        try { showShade.invoke(panel) }
                                        catch (t: Throwable) { HookEnv.log("Locked shade transition failed", t) }
                                    }
                                }
                            }
                            return@intercept true
                        }
                    }
                }
            }
            chain.proceed()
        }
        if (gestureHook == null) {
            // The context hook alone has no behavior change.
            return 0
        }
        installed = true
        return 2
    }

    private fun eligible(panel: Any, owner: Any): Boolean {
        if (!GlassConfig.enabled || !ModulePrefs.boolean(PrefKeys.IOS_LOCKSCREEN_GESTURES, false) ||
            DozeTracker.isDozing || PinKeyMotion.showingPanel() || panel.field("mBarState") != 1 ||
            panel.field("mDozing") != false || panel.field("mBouncerShowing") != false ||
            panel.field("mIsLockStarOnTouchDown") != false) return false
        val state = panel.field("mKeyguardStateController") ?: return false
        if (state.field("mShowing") != true || state.field("mOccluded") != false ||
            state.field("mKeyguardGoingAway") != false || state.field("mKeyguardFadingAway") != false) return false
        val editor = owner.field("editModeAnimatorController") ?: return false
        return editor.call("isEditMode") == false
    }
}
