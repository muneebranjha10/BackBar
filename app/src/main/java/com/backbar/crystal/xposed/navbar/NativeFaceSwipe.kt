package com.backbar.crystal.xposed.navbar

import android.animation.ValueAnimator
import com.backbar.crystal.xposed.hook.call
import java.lang.ref.WeakReference
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.DozeTracker
import com.backbar.crystal.xposed.systemui.GlassConfig
import com.backbar.crystal.xposed.systemui.PinKeyMotion

/** Observe the stock transition. No saved continuation, authentication
 * request, credential UI, or timer in the path to the native keypad. */
internal object NativeFaceSwipe {
    private const val TAG = "LiquidBarFaceSwipe"
    private const val CALLBACK = "com.android.systemui.shade.NotificationPanelViewController\$4"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private val main = Handler(Looper.getMainLooper())
    private var active: Scan? = null

    private var panelRef = WeakReference<Any>(null)
    private var monitorRef = WeakReference<Any>(null)
    private val checkScan = Runnable {
        Guard.run(TAG, Unit) {
            if (!enabled()) stop()
            else panelRef.get()?.let { onSwipe(it) }
        }
    }

    fun observePanel(panel: Any) {
        panelRef = WeakReference(panel)
        schedule()
    }

    private fun schedule() {
        main.removeCallbacks(checkScan)
        main.post(checkScan)
        // Face detection may start before the shade gains focus.
        main.postDelayed(checkScan, 120L)
        main.postDelayed(checkScan, 420L)
    }

    fun install(): Int {
        var count = 0
        val controller = HookEnv.findClass("com.android.systemui.shade.NotificationPanelViewController")
        for (name in listOf("onViewAttached", "onFinishInflate", "onBarStateChanged", "setDozing", "setBouncerShowing")) {
            count += controller.hookAllAfter(name) { chain, _ ->
                val panel = chain.thisObject ?: return@hookAllAfter
                main.post { panelRef = WeakReference(panel); schedule() }
            }
        }
        val monitor = HookEnv.findClass("com.android.keyguard.KeyguardUpdateMonitor")
        for (name in listOf("setFaceRunningState", "onFaceRunningStateChanged", "handleStartedWakingUp", "updateFaceListeningState")) {
            count += monitor.hookAllAfter(name) { chain, _ ->
                val owner = chain.thisObject ?: return@hookAllAfter
                main.post { monitorRef = WeakReference(owner); schedule() }
            }
        }
        DozeTracker.addListener { if (DozeTracker.isDozing) main.post { stop() } else schedule() }
        ModulePrefs.addListener { schedule() }
        // One UI always executes the original method first, even if a
        // drawable fails, another swipe arrives or the window detaches.
        return count + HookEnv.findClass(CALLBACK).hookAllAfter("onUnlockExecuted") { chain, _ ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookAllAfter
            val panel = chain.thisObject.field("this\$0") ?: return@hookAllAfter
            Guard.run(TAG, Unit) { LockscreenHomeIndicator.onNativeTransition(panel) }
            onSwipe(panel)
        }
    }

    private fun enabled() = GlassConfig.enabled && !DozeTracker.isDozing &&
        ModulePrefs.boolean(PrefKeys.FACE_UNLOCK_MOTION, false) && ValueAnimator.areAnimatorsEnabled()

    fun onSwipe(panel: Any) = Guard.run(TAG, Unit) {
        if (!enabled()) { stop(); return@run }
        active?.let { old ->
            if (old.panel === panel && showingScan(old.root,old.panel,old.state,old.monitor)) return@run
            stop()
        }
        val view = (panel.field("mView") ?: panel.field("mPanelView")) as? View ?: return@run
        var root = view
        while (root.javaClass.name != ROOT && !root.javaClass.simpleName.endsWith("NotificationShadeWindowView"))
            root = root.parent as? View ?: return@run
        val state = panel.field("mKeyguardStateController") ?: panel.field("keyguardStateController") ?: return@run
        val monitor = panel.field("mUpdateMonitor") ?: panel.field("mKeyguardUpdateMonitor") ?: monitorRef.get() ?: return@run
        if (!showingScan(root, panel, state, monitor)) return@run
        stop()
        val scan = Scan(root, panel, state, monitor)
        active = scan
        try {
            scan.attach()
        } catch (error: Throwable) {
            stop()
            throw error
        }
    }

    private fun showingScan(root: View, panel: Any, state: Any, monitor: Any): Boolean =
        root.isAttachedToWindow && root.isShown && root.windowVisibility == View.VISIBLE &&
            root.display?.displayId == 0 &&
            root.width > 0 && root.height > 0 && !PinKeyMotion.coversClock() &&
            (panel.field("mBarState") ?: panel.field("mStatusBarStateController").call("getState")) == 1 && panel.field("mDozing") != true &&
            root.field("mBouncerShowing") != true && panel.field("mBouncerShowing") != true &&
            (state.field("mShowing") ?: state.call("isShowing")) == true &&
            (state.field("mOccluded") ?: state.call("isOccluded")) == false && state.field("mKeyguardGoingAway") != true &&
            state.field("mKeyguardFadingAway") != true &&
            (state.field("mPrimaryBouncerShowing") ?: state.call("isPrimaryBouncerShowing")) != true &&
            (state.field("mCanDismissLockScreen") ?: state.call("canDismissLockScreen")) != true &&
            monitor.field("mPrimaryBouncerIsOrWillBeShowing") != true &&
            (monitor.field("mFaceRunningState") == 1 || monitor.call("isFaceDetectionRunning") == true)

    fun stop() {
        val scan = active ?: return
        active = null
        scan.detach()
    }

    private class Scan(val root: View, val panel: Any, val state: Any, val monitor: Any) :
        View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener, Runnable {
        private val glyph = FaceUnlockVisual(root)
        private var icon: View? = null
        private var saved = 1f
        private var retry = 0L
        private val pos = IntArray(2)
        private val base = IntArray(2)
        private fun restoreIcon() {
            val v = icon ?: return
            icon = null
            if (v.transitionAlpha == 0f) v.transitionAlpha = saved
        }
        private fun overlaps(v: View): Boolean {
            if (!v.isAttachedToWindow || !v.isShown || v.width !in 1..glyph.bounds.width() ||
                v.height !in 1..glyph.bounds.height()) return false
            v.getLocationInWindow(pos)
            return glyph.bounds.contains(pos[0]-base[0]+v.width/2,pos[1]-base[1]+v.height/2)
        }
        private fun maskIcon() {
            root.getLocationInWindow(base)
            icon?.let {
                if (overlaps(it)) {
                    if (it.transitionAlpha != 0f) { saved = it.transitionAlpha; it.transitionAlpha = 0f }
                    return
                }
                restoreIcon()
            }
            val now = android.os.SystemClock.uptimeMillis()
            if (now < retry) return
            retry = now + 200L
            for (name in listOf("sec_lock_icon", "sec_lock_icon_view", "lock_icon", "lock_icon_view", "keyguard_lock_icon",
                "lock_icon_image", "keyguard_lock_icon_view", "lock_icon_container")) {
                val id = root.resources.getIdentifier(name,"id","com.android.systemui")
                if (id == 0) continue
                val v = root.findViewById<View>(id) ?: continue
                if (!overlaps(v)) continue
                icon = v
                saved = v.transitionAlpha
                v.transitionAlpha = 0f
                return
            }
        }
        private val tree = root.viewTreeObserver
        fun attach() {
            root.addOnAttachStateChangeListener(this)
            tree.addOnPreDrawListener(this)
            // Bound only the lifetime of the drawing if the screen stops drawing.
            main.postDelayed(this, ReferenceFaceMotion.TIMEOUT_MS)
            root.overlay.add(glyph)
            glyph.start()
            maskIcon()
        }
        override fun onPreDraw(): Boolean {
            if (!Guard.run(TAG, false) { enabled() && showingScan(root, panel, state, monitor) }) run()
            else runCatching { maskIcon() }.onFailure { run() }
            return true
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = run()
        override fun run() { if (active === this) stop() }
        fun detach() {
            main.removeCallbacks(this)
            root.removeOnAttachStateChangeListener(this)
            if (tree.isAlive) tree.removeOnPreDrawListener(this)
            runCatching { restoreIcon() }
            runCatching { root.overlay.remove(glyph) }
            runCatching { glyph.stop() }
        }
    }
}
