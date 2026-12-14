package com.backbar.crystal.xposed.navbar

import android.app.KeyguardManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.DozeTracker
import com.backbar.crystal.xposed.systemui.GlassConfig

/**
 * Samsung's confirmed unlock swipe callback posts mHideExpandedRunnable.
 * For an eligible native face attempt, defer ONLY that existing transition
 * request for at most 5 seconds. Never alter authentication state, inject
 * credentials, or invoke any bypass / dismiss API. Native code decides what
 * happens after the existing runnable is posted.
 */
internal object NativeFaceSwipe {
    private const val TAG = "LiquidBarFaceSwipe"
    private const val CALLBACK = "com.android.systemui.shade.NotificationPanelViewController\$4"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private val main = Handler(Looper.getMainLooper())
    private data class Pending(val panel: Any, val state: Any, val monitor: Any,
        val view: View, val root: View, val continuation: Runnable,
        val glyph: FaceUnlockVisual, val deadline: Long, var sawRunning: Boolean)
    private var pending: Pending? = null
    private val tick = Runnable { poll() }

    fun install(): Int {
        val type = HookEnv.findClass(CALLBACK) ?: return 0
        val method = type.declaredMethods.firstOrNull {
            it.name == "onUnlockExecuted" && it.parameterCount == 0 && it.returnType == Void.TYPE
        } ?: return 0
        val handle = method.intercept { chain ->
            val panel = chain.thisObject.field("this\$0")
            if (Looper.myLooper() != Looper.getMainLooper() || panel == null)
                return@intercept chain.proceed()
            // A second confirmed swipe immediately invokes the stock transition.
            if (pending != null) {
                clear()
                return@intercept chain.proceed()
            }
            val accepted = try { begin(panel) } catch (t: Throwable) {
                clear()
                HookEnv.log("$TAG: preparation failed; stock callback retained", t)
                false
            }
            if (accepted) null else chain.proceed()
        } ?: return 0
        ModulePrefs.addListener { if (!enabled()) main.post { finish(true, "disabled") } }
        DozeTracker.addListener { main.post { if (DozeTracker.isDozing) finish(false, "dozing") } }
        Log.i(TAG, "Native onUnlockExecuted hook installed")
        return 1
    }

    private fun enabled() = GlassConfig.enabled &&
        ModulePrefs.boolean(PrefKeys.FACE_UNLOCK_MOTION, false)

    private fun begin(panel: Any): Boolean {
        if (!enabled() || DozeTracker.isDozing) return false
        val view = panel.field("mView") as? View ?: return false
        val state = panel.field("mKeyguardStateController") ?: return false
        val monitor = panel.field("mUpdateMonitor") ?: return false
        val continuation = panel.field("mHideExpandedRunnable") as? Runnable ?: return false
        if (!isLocked(panel, state, view)) return false
        if (state.field("mSecure") != true || state.field("mCanDismissLockScreen") != false) return false
        val km = view.context.getSystemService(KeyguardManager::class.java) ?: return false
        if (!km.isDeviceSecure || !km.isKeyguardLocked) return false
        // Face disabled, not enrolled, or prohibited by strong auth -> stock PIN immediately.
        if (monitor.call("isFaceEnabledAndEnrolled") != true ||
            monitor.call("isUnlockWithFacePossible") != true) {
            Log.i(TAG, "Native face unavailable; using normal credential transition")
            return false
        }
        var ancestor: View? = view
        while (ancestor != null && ancestor.javaClass.name != ROOT)
            ancestor = ancestor.parent as? View
        val root = ancestor ?: return false
        if (!root.isAttachedToWindow || !root.isShown || root.width <= 0 ||
            root.height <= 0 || root.display?.displayId != 0) return false
        val running = monitor.call("isFaceAuthOrDetectionRunning") == true
        val glyph = FaceUnlockVisual(root)
        val p = Pending(panel, state, monitor, view, root, continuation, glyph,
            SystemClock.uptimeMillis() + ReferenceFaceMotion.TIMEOUT_MS, running)
        pending = p
        root.overlay.add(glyph)
        glyph.start(running)
        // Independent timer ensures the original native transition cannot get stuck
        // if no frames are rendered or no biometric callback is delivered.
        main.postDelayed(tick, 50L)
        Log.i(TAG, "Native swipe accepted; face wait started, running=$running")
        return true
    }

    private fun isLocked(panel: Any, state: Any, view: View): Boolean {
        val power = view.context.getSystemService(PowerManager::class.java) ?: return false
        return view.isAttachedToWindow && power.isInteractive && !DozeTracker.isDozing &&
            panel.field("mBarState") == 1 && panel.field("mDozing") == false &&
            panel.field("mBouncerShowing") == false && state.field("mShowing") == true &&
            state.field("mOccluded") == false && state.field("mKeyguardGoingAway") == false &&
            state.field("mKeyguardFadingAway") == false && state.field("mPrimaryBouncerShowing") == false
    }

    private fun poll() {
        val p = pending ?: return
        try {
            if (!isLocked(p.panel, p.state, p.view) || !p.root.isAttachedToWindow) {
                finish(false, "native state changed")
                return
            }
            val faceRunning = p.monitor.call("isFaceAuthOrDetectionRunning") == true
            if (faceRunning) p.sawRunning = true
            val now = SystemClock.uptimeMillis()
            val authenticated = p.state.field("mCanDismissLockScreen") == true
            val canTryFace = p.monitor.call("isUnlockWithFacePossible") == true
            when {
                !enabled() -> finish(true, "disabled")
                authenticated -> finish(true, "native authentication state changed")
                now >= p.deadline -> finish(true, "5 second timeout")
                !canTryFace -> finish(true, "native face unavailable")
                p.sawRunning && !faceRunning -> finish(true, "native face attempt ended")
                else -> {
                    p.root.postInvalidateOnAnimation()
                    main.postDelayed(tick, 50L)
                }
            }
        } catch (t: Throwable) {
            HookEnv.log("$TAG: polling failed; returning to stock transition", t)
            finish(true, "error")
        }
    }

    private fun clear(): Pending? {
        val p = pending ?: return null
        pending = null
        main.removeCallbacks(tick)
        runCatching { p.glyph.stop(); p.root.overlay.remove(p.glyph) }
        return p
    }

    private fun finish(continueStock: Boolean, reason: String) {
        val p = clear() ?: return
        Log.i(TAG, "Face wait ended: $reason, continue=$continueStock")
        if (!continueStock || !isLocked(p.panel, p.state, p.view)) return
        // This is the SAME runnable posted by Samsung's original callback.
        // It evaluates current credentials/lock state itself, including strong auth.
        p.view.post(p.continuation)
    }
}
