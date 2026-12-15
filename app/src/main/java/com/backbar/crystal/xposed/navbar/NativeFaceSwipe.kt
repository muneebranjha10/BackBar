package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import android.app.KeyguardManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.View
import java.lang.ref.WeakReference
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.DozeTracker
import com.backbar.crystal.xposed.systemui.GlassConfig

/**
 * Keep the original Samsung transition runnable. Non-face swipes get a
 * short, bounded cosmetic prelude; only a genuine running face scan gets
 * the longer animation. Never change biometric or credential state.
 */
internal object NativeFaceSwipe {
    private const val TAG = "LiquidBarFaceSwipe"
    private const val CALLBACK = "com.android.systemui.shade.NotificationPanelViewController\$4"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private val main = Handler(Looper.getMainLooper())
    private data class Pending(val panel: Any, val state: Any, val monitor: Any,
        val view: WeakReference<View>, val root: WeakReference<View>, val continuation: Runnable,
        val glyph: FaceUnlockVisual, var deadline: Long,
        var waitForFace: Boolean, val requestedAt: Long, val eligibleFace: Boolean, val user: Int,
        var scanStoppedAt: Long = -1L,
        var successUntil: Long = 0L,
        var failureUntil: Long = 0L)
    private var pending: Pending? = null
    private val tick = Runnable { poll() }
    private val onDetach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            if (pending?.root?.get() === v) clear()
        }
    }

    fun install(): Int {
        var hooks = CredentialTransitionLabel.install()
        val monitor = HookEnv.findClass("com.android.keyguard.KeyguardUpdateMonitor")
        for (name in listOf("handleFaceAuthenticated", "onFaceAuthenticated")) {
            hooks += monitor.hookAllAfter(name) { chain, _ ->
                val p = pending ?: return@hookAllAfter
                if (p.monitor !== chain.thisObject || chain.args.firstOrNull() != p.user) return@hookAllAfter
                val check = Runnable {
                    if (pending === p && currentUser() == p.user) confirmFaceSuccess(p)
                }
                if (Looper.myLooper() == Looper.getMainLooper()) check.run() else main.post(check)
            }
        }
        hooks += monitor.hookAllAfter("handleFaceAuthFailed") { chain, _ ->
            val p = pending ?: return@hookAllAfter
            if (Looper.myLooper() != Looper.getMainLooper() || !p.waitForFace ||
                p.monitor !== chain.thisObject || p.successUntil != 0L) return@hookAllAfter
            p.glyph.fail()
            p.failureUntil = minOf(p.deadline,SystemClock.uptimeMillis()+435L)
        }
        val type = HookEnv.findClass(CALLBACK) ?: return hooks
        val method = type.declaredMethods.firstOrNull {
            it.name == "onUnlockExecuted" && it.parameterCount == 0 && it.returnType == Void.TYPE
        } ?: return hooks
        val handle = method.intercept { chain ->
            val panel = chain.thisObject.field("this\$0")
            if (Looper.myLooper() != Looper.getMainLooper() || panel == null)
                return@intercept chain.proceed()
            if (pending != null) {
                clear()
                return@intercept chain.proceed()
            }
            val wait = try { begin(panel) } catch (t: Throwable) {
                clear()
                HookEnv.log("$TAG: visual preparation failed; stock callback retained", t)
                false
            }
            if (wait) null else chain.proceed()
        } ?: return hooks
        ModulePrefs.addListener { if (!enabled()) main.post { finish(true,"disabled") } }
        DozeTracker.addListener { main.post { if (DozeTracker.isDozing) finish(false,"dozing") } }
        Log.i(TAG,"Credential transition hooks installed")
        return hooks+1
    }

    private fun enabled() = GlassConfig.enabled &&
        ModulePrefs.boolean(PrefKeys.FACE_UNLOCK_MOTION,false)

    private fun begin(panel: Any): Boolean {
        if (!enabled() || DozeTracker.isDozing) return false
        val view = panel.field("mView") as? View ?: return false
        val state = panel.field("mKeyguardStateController") ?: return false
        val monitor = panel.field("mUpdateMonitor") ?: return false
        val continuation = panel.field("mHideExpandedRunnable") as? Runnable ?: return false
        if (!isLocked(panel,state,view)) return false
        if (state.field("mSecure") != true || state.field("mCanDismissLockScreen") != false) return false
        val km = view.context.getSystemService(KeyguardManager::class.java) ?: return false
        if (!km.isDeviceSecure || !km.isKeyguardLocked) return false
        val label = CredentialTransitionLabel.label(monitor) ?: return false
        var ancestor: View? = view
        while (ancestor != null && ancestor.javaClass.name != ROOT) ancestor = ancestor.parent as? View
        val root = ancestor ?: return false
        if (!root.isAttachedToWindow || !root.isShown || root.width <= 0 ||
            root.height <= 0 || root.display?.displayId != 0) return false
        val user = currentUser() ?: return false
        if (view.context.call("getUserId") != user) return false
        val enrolled = monitor.call("isFaceEnabledAndEnrolled") == true
        // This firmware's zero-argument overload is a stub returning false.
        // The user-specific overload checks support, enrollment and isFaceDisabled.
        // Read it for the active user only; never replace the result or any policy.
        val possible = facePossible(monitor, user)
        val rawRunning = scannerRunning(monitor)
        val running = enrolled && possible && rawRunning
        Log.i(TAG,"Native face status: enrolled=$enrolled allowedForUser=$possible scannerRunning=$rawRunning visual=$running")
        val now = SystemClock.uptimeMillis()
        val glyph = FaceUnlockVisual(root)
        val p = Pending(panel,state,monitor,WeakReference(view),WeakReference(root),continuation,glyph,
            now + if (running) ReferenceFaceMotion.TIMEOUT_MS else 850L,running,now,enrolled && possible,user)
        pending = p
        root.addOnAttachStateChangeListener(onDetach)
        root.overlay.add(glyph)
        glyph.start(running,label,LockscreenHomeIndicator.transitionWallpaper(root))
        if (p.eligibleFace && !running) {
            // Verified Samsung KeyguardUpdateMonitor.requestFaceAuth(String).
            // It is only a request to the existing native biometric service;
            // strong-auth, enrollment, lockout and native policy still decide.
            try {
                monitor.call("requestFaceAuth", "LiquidBar unlock swipe")
                Log.i(TAG,"Requested native face scan; awaiting actual running state")
            } catch (t: Throwable) {
                HookEnv.log("$TAG: native face request failed",t)
            }
        }
        main.postDelayed(tick,16L)
        Log.i(TAG,"Confirmed swipe; active face=$running credential=$label")
        // Both variants use the exact stock continuation, with a shorter
        // deadline for the non-face visual. A repeated swipe skips the wait.
        return true
    }

    // Samsung may set face-specific authentication before publishing
    // mCanDismissLockScreen. Read the actual native face result, never infer
    // success from the generic dismiss flag, a timer, or fingerprint.
    private fun confirmFaceSuccess(p: Pending) {
        if (p.successUntil != 0L || currentUser() != p.user || !p.eligibleFace ||
            p.monitor.call("getIsFaceAuthenticated") != true) return
        if (!p.waitForFace) {
            p.waitForFace = true
            p.glyph.activateFace()
        }
        val remaining = p.glyph.success()
        p.successUntil = minOf(p.requestedAt + ReferenceFaceMotion.TIMEOUT_MS,
            SystemClock.uptimeMillis() + remaining)
        p.deadline = maxOf(p.deadline,p.successUntil)
        Log.i(TAG,"Confirmed native face success; visual until ${p.successUntil}")
    }

    private fun currentUser(): Int? =
        ActivityManager::class.java.callStatic("getCurrentUser") as? Int

    private fun facePossible(monitor: Any, user: Int): Boolean {
        if (currentUser() != user) return false
        // Only fall back to the older signature if the user-specific one
        // is absent/unreadable, not if its answer is false.
        val result = monitor.call("isUnlockWithFacePossible", user) as? Boolean
        return result ?: (monitor.call("isUnlockWithFacePossible") == true)
    }

    private fun scannerRunning(monitor: Any): Boolean =
        monitor.call("isFaceAuthOrDetectionRunning") == true ||
            monitor.field("mFaceRunningState") == 1

    private fun isLocked(panel: Any,state: Any,view: View): Boolean {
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
            val view = p.view.get()
            if (view == null || currentUser() != p.user || !isLocked(p.panel,p.state,view) ||
                p.root.get()?.isAttachedToWindow != true) {
                finish(false,"native state changed")
                return
            }
            val now = SystemClock.uptimeMillis()
            confirmFaceSuccess(p)
            p.glyph.requestWallpaperIfNeeded()
            if (!p.waitForFace && p.eligibleFace && now-p.requestedAt <= 650L &&
                p.monitor.call("isFaceEnabledAndEnrolled") == true &&
                facePossible(p.monitor,p.user) && scannerRunning(p.monitor)) {
                p.waitForFace = true
                p.deadline = p.requestedAt + ReferenceFaceMotion.TIMEOUT_MS
                p.glyph.activateFace()
                Log.i(TAG,"Native face scan became active after swipe")
            }
            val scanning = scannerRunning(p.monitor)
            if (scanning) p.scanStoppedAt = -1L
            else if (p.waitForFace && p.scanStoppedAt < 0L) p.scanStoppedAt = now
            when {
                !enabled() -> finish(true,"disabled")
                now >= p.deadline -> finish(true,"visual deadline")
                !p.waitForFace -> {
                    val visible = p.glyph.firstVisibleAt
                    if (p.state.field("mCanDismissLockScreen") == true ||
                        (visible >= 0L && now-visible >= 450L && (!p.eligibleFace || now-p.requestedAt >= 650L)))
                        finish(true,"credential prelude completed")
                    else main.postDelayed(tick,16L)
                }
                p.successUntil > 0L && now < p.successUntil -> main.postDelayed(tick,16L)
                p.successUntil > 0L -> finish(true,"confirmed face animation completed")
                p.state.field("mCanDismissLockScreen") == true -> finish(true,"native authentication changed")
                p.failureUntil > 0L && now < p.failureUntil -> main.postDelayed(tick,16L)
                p.failureUntil > 0L -> finish(true,"face failure")
                !facePossible(p.monitor,p.user) -> finish(true,"face unavailable")
                p.scanStoppedAt >= 0L && now-p.scanStoppedAt >= 220L -> finish(true,"face attempt ended")
                else -> main.postDelayed(tick,50L)
            }
        } catch (t: Throwable) {
            HookEnv.log("$TAG: polling failed; stock transition retained",t)
            finish(true,"error")
        }
    }

    private fun clear(): Pending? {
        val p = pending ?: return null
        pending = null
        main.removeCallbacks(tick)
        val root = p.root.get()
        root?.removeOnAttachStateChangeListener(onDetach)
        runCatching { p.glyph.stop() }
        runCatching { root?.overlay?.remove(p.glyph) }
        return p
    }

    private fun finish(continueStock: Boolean,reason: String) {
        val p = clear() ?: return
        Log.i(TAG,"Visual ended: $reason")
        val view = p.view.get() ?: return
        if (continueStock && currentUser() == p.user && isLocked(p.panel,p.state,view))
            view.post(p.continuation)
    }
}
