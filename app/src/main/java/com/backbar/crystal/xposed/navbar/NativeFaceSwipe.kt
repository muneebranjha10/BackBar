package com.backbar.crystal.xposed.navbar

import android.animation.ValueAnimator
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

    fun install(): Int {
        DozeTracker.addListener { if (DozeTracker.isDozing) main.post { stop() } }
        ModulePrefs.addListener { if (!enabled()) main.post { stop() } }
        // One UI always executes the original method first, even if a
        // drawable fails, another swipe arrives or the window detaches.
        return HookEnv.findClass(CALLBACK).hookAllAfter("onUnlockExecuted") { chain, _ ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookAllAfter
            val panel = chain.thisObject.field("this\$0") ?: return@hookAllAfter
            Guard.run(TAG, Unit) { LockscreenHomeIndicator.onNativeTransition(panel) }
            onSwipe(panel)
        }
    }

    private fun enabled() = GlassConfig.enabled && !DozeTracker.isDozing &&
        ModulePrefs.boolean(PrefKeys.FACE_UNLOCK_MOTION, false) && ValueAnimator.areAnimatorsEnabled()

    fun onSwipe(panel: Any) = Guard.run(TAG, Unit) {
        if (!enabled() || active?.panel === panel) return@run
        val view = panel.field("mView") as? View ?: return@run
        var root = view
        while (root.javaClass.name != ROOT) root = root.parent as? View ?: return@run
        val state = panel.field("mKeyguardStateController") ?: return@run
        val monitor = panel.field("mUpdateMonitor") ?: return@run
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
            root.hasWindowFocus() && root.display?.displayId == 0 &&
            root.width > 0 && root.height > 0 && !PinKeyMotion.showingPanel() &&
            panel.field("mBarState") == 1 && panel.field("mDozing") == false &&
            panel.field("mBouncerShowing") == false && state.field("mShowing") == true &&
            state.field("mOccluded") == false && state.field("mKeyguardGoingAway") == false &&
            state.field("mKeyguardFadingAway") == false && state.field("mPrimaryBouncerShowing") == false &&
            state.field("mCanDismissLockScreen") == false &&
            monitor.field("mPrimaryBouncerIsOrWillBeShowing") != true &&
            monitor.field("mFaceRunningState") == 1

    fun stop() {
        val scan = active ?: return
        active = null
        scan.detach()
    }

    private class Scan(val root: View, val panel: Any, val state: Any, val monitor: Any) :
        View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener, Runnable {
        private val glyph = FaceUnlockVisual(root)
        private val tree = root.viewTreeObserver
        fun attach() {
            root.addOnAttachStateChangeListener(this)
            tree.addOnPreDrawListener(this)
            // Bound only the lifetime of the drawing if the screen stops drawing.
            main.postDelayed(this, ReferenceFaceMotion.TIMEOUT_MS)
            root.overlay.add(glyph)
            glyph.start()
        }
        override fun onPreDraw(): Boolean {
            if (!Guard.run(TAG, false) { enabled() && showingScan(root, panel, state, monitor) }) run()
            return true
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = run()
        override fun run() { if (active === this) stop() }
        fun detach() {
            main.removeCallbacks(this)
            root.removeOnAttachStateChangeListener(this)
            if (tree.isAlive) tree.removeOnPreDrawListener(this)
            runCatching { root.overlay.remove(glyph) }
            runCatching { glyph.stop() }
        }
    }
}
