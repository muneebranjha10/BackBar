package com.backbar.crystal.xposed.systemui

import android.app.KeyguardManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.ui.components.FaceScanPanel
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * Samsung SystemUI adapter for the video-inspired FaceScanPanel.
 * Cosmetic only: no authentication, unlock timing, camera, input or native icon changes.
 */
internal object FaceAuthAnimation {
    private const val MONITOR = "com.android.keyguard.KeyguardUpdateMonitor"
    private const val HOST = "com.android.keyguard.SecLockIconView"
    private const val CONTROLLER = "com.android.keyguard.SecLockIconViewController"
    private val main = Handler(Looper.getMainLooper())
    private var host = WeakReference<View>(null)
    private var monitor = WeakReference<Any>(null)
    private var owner = WeakReference<ViewGroup>(null)
    private var animation: FaceScanPanel? = null
    private var phase = 0 // hidden / native face scan / accepted face success
    private val expire = Runnable { clear() }
    private val scanStopped = Runnable { if (phase == 1) clear() }
    private val hostLocation = IntArray(2)
    private val rootLocation = IntArray(2)
    private val layoutListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
        event("layout") {
            if (host.get() === view && phase == 0) monitor.get()?.let {
                if (it.call("isFaceAuthOrDetectionRunning") == true) scanning()
            }
        }
    }

    private val validate = object : Runnable {
        override fun run() {
            Guard.run("FaceAuthAnimation.validate", Unit) {
                val h = host.get()
                val root = owner.get()
                if (h == null || root == null || !h.isAttachedToWindow || !h.isShown ||
                    h.rootView !== root || !allowed(h) || !place(h, root)) clear()
                else main.postDelayed(this, 80L)
            }
        }
    }

    private fun enabled() = GlassConfig.enabled && !DozeTracker.isDozing &&
        ModulePrefs.boolean(PrefKeys.FACE_AUTH_ANIMATION, false)

    private fun allowed(v: View): Boolean = enabled() && runCatching {
        v.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true &&
            v.context.getSystemService(PowerManager::class.java)?.isInteractive == true
    }.getOrDefault(false)

    // Method names and descriptors confirmed in the supplied Samsung classes.dex.
    fun install(): Int {
        val cls = HookEnv.findClass(MONITOR)
        val anchor = HookEnv.findClass(HOST)
        if (cls == null || anchor == null ||
            cls.declaredMethods.none { it.name == "onFaceAuthenticated" &&
                it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)) } ||
            cls.declaredMethods.none { it.name == "isFaceAuthOrDetectionRunning" && it.parameterCount == 0 }) return 0

        var count = cls.hookAllAfter("onFaceAuthenticated") { chain, _ ->
            val instance = chain.thisObject ?: return@hookAllAfter
            val user = chain.args.firstOrNull() as? Int ?: return@hookAllAfter
            event("success") {
                // Never infer success from a scan stopping, timer, fingerprint or generic unlock.
                if (instance.call("getIsFaceAuthenticated") == true &&
                    instance.call("getUserUnlockedWithFace", user) == true &&
                    instance.call("getUserCanSkipBouncer", user) == true) confirmed()
            }
        }
        if (count == 0) return 0
        count += cls.hookAllAfter("setFaceRunningState") { chain, _ ->
            val instance = chain.thisObject ?: return@hookAllAfter
            event("running") {
                monitor = WeakReference(instance)
                updateRunning(instance)
            }
        }
        count += cls.hookAllAfter("handleFaceAcquired") { chain, _ ->
            val instance = chain.thisObject ?: return@hookAllAfter
            event("acquired") {
                monitor = WeakReference(instance)
                if (instance.call("isFaceAuthOrDetectionRunning") == true) scanning()
            }
        }
        for (method in listOf("handleFaceAuthFailed", "handleFaceError")) {
            count += cls.hookAllAfter(method) { _, _ ->
                event("failed") { if (phase == 1) clear() }
            }
        }
        for (method in listOf("handleStartedGoingToSleep", "handleFinishedGoingToSleep", "handleUserSwitching")) {
            count += cls.hookAllAfter(method) { _, _ -> event("reset") { clear() } }
        }
        count += anchor.hookAllAfter("onFinishInflate") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            event("inflate") { registerHost(view) }
        }
        count += anchor.hookAllAfter("setVisibility") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            event("visibility") {
                if (view.isShown && view.isAttachedToWindow) registerHost(view)
                else if (host.get() === view) clear()
            }
        }
        val controller = HookEnv.findClass(CONTROLLER)
        count += controller.hookAllAfter("onViewAttached") { chain, _ ->
            val view = chain.thisObject.field("mView") as? View ?: return@hookAllAfter
            if (anchor.isInstance(view)) event("attached") { registerHost(view) }
        }
        count += controller.hookAllAfter("onViewDetached") { chain, _ ->
            val view = chain.thisObject.field("mView") as? View ?: return@hookAllAfter
            event("detached") {
                if (host.get() === view) { clear(); view?.removeOnLayoutChangeListener(layoutListener); host.clear() }
            }
        }
        DozeTracker.addListener(::refresh)
        return count
    }

    private fun event(tag: String, body: () -> Unit) {
        val task = Runnable { Guard.run("FaceAuthAnimation." + tag, Unit) { body() } }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else main.post(task)
    }

    private fun registerHost(view: View) {
        if (host.get() !== view) {
            clear()
            host.get()?.removeOnLayoutChangeListener(layoutListener)
            host = WeakReference(view)
            view.addOnLayoutChangeListener(layoutListener)
        }
        if (phase == 0) monitor.get()?.let {
            if (it.call("isFaceAuthOrDetectionRunning") == true) scanning()
        }
    }

    private fun updateRunning(instance: Any) {
        when (instance.call("isFaceAuthOrDetectionRunning")) {
            true -> scanning()
            false -> {
                main.removeCallbacks(scanStopped)
                // The native running=false callback can precede accepted face success.
                main.postDelayed(scanStopped, 160L)
            }
        }
    }

    private fun place(h: View, root: ViewGroup): Boolean {
        val v = animation ?: return false
        if (root.width <= 0 || root.height <= 0 || h.width <= 0 || h.height <= 0) return false
        val density = root.resources.displayMetrics.density
        // Samsung's host may span the entire display; anchor to its actual icon.
        val icon = listOf("mSecLockIcon", "mLottieIcon", "mlockIcon")
            .mapNotNull { h.field(it) as? View }
            .firstOrNull { it.isShown && it.width > 0 && it.height > 0 } ?: h
        icon.getLocationOnScreen(hostLocation)
        root.getLocationOnScreen(rootLocation)
        val gap = (6f * density).roundToInt()
        val safeTop = root.rootWindowInsets?.getInsetsIgnoringVisibility(
            android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout())?.top ?: 0
        val left = hostLocation[0] - rootLocation[0]
        val top = hostLocation[1] - rootLocation[1]
        val right = left + icon.width
        val bottom = top + icon.height
        // Keep the entire card above the clock/date region. Try centered above
        // the lock first; otherwise use the free space beside the native icon.
        // Never cover the native lock, camera privacy indicator or status bar.
        val desired = (FaceScanPanel.SIDE_DP * density).roundToInt()
        val above = top - gap - desired
        val centerX = left + icon.width / 2 - desired / 2
        val side: Int
        val x: Int
        val y: Int
        if (above >= safeTop && centerX >= gap && centerX + desired <= root.width - gap) {
            side = desired
            x = centerX
            y = above
        } else {
            val available = bottom + (10f * density).roundToInt() - safeTop
            side = minOf(desired, available)
            if (side < (32f * density).roundToInt()) return false
            y = (top + icon.height / 2 - side / 2).coerceAtLeast(safeTop)
            if (y + side > bottom + (10f * density).roundToInt()) return false
            x = when {
                right + gap + side <= root.width - gap -> right + gap
                left - gap - side >= gap -> left - gap - side
                else -> return false
            }
        }
        if (x < 0 || x + side > root.width || y < safeTop || y + side > root.height) return false
        if (v.width != side || v.height != side) {
            val spec = View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY)
            v.measure(spec, spec)
        }
        if (v.left != x || v.top != y || v.width != side || v.height != side)
            v.layout(x, y, x + side, y + side)
        return true
    }

    private fun ensureView(): Boolean {
        val h = host.get() ?: return false
        if (!h.isAttachedToWindow || !h.isShown || !allowed(h)) return false
        val root = h.rootView as? ViewGroup ?: return false
        if (animation != null && owner.get() === root) return place(h, root)
        clear()
        // Non-interactive presentation; original FaceGlyph artwork is retained.
        val v = FaceScanPanel(h.context).apply {
            isClickable = false
            isLongClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (!v.hasReferenceFrames) return false
        animation = v
        owner = WeakReference(root)
        if (!place(h, root)) { clear(); return false }
        root.overlay.add(v)
        // Overlay children are not laid out by the normal parent layout pass.
        if (!place(h, root)) { clear(); return false }
        main.post(validate)
        return true
    }

    private fun scanning() {
        main.removeCallbacks(scanStopped)
        if (phase == 2 || !ensureView()) return
        if (phase == 1) return
        phase = 1
        animation?.begin()
        main.removeCallbacks(expire)
        main.postDelayed(expire, 8000L)
    }

    private fun confirmed() {
        if (phase == 2 || !ensureView()) return
        phase = 2
        main.removeCallbacks(scanStopped)
        main.removeCallbacks(expire)
        val v = animation ?: return
        v.confirmed()
        main.postDelayed(expire, v.remainingSuccessMs() + 500L)
    }

    private fun clear() {
        main.removeCallbacks(expire)
        main.removeCallbacks(scanStopped)
        main.removeCallbacks(validate)
        val v = animation
        val root = owner.get()
        animation = null
        owner.clear()
        phase = 0
        if (v != null) {
            v.reset()
            root?.overlay?.remove(v)
        }
    }

    fun refresh() {
        event("refresh") {
            val h = host.get()
            if (!enabled() || h == null || !allowed(h)) clear()
            else monitor.get()?.let { if (it.call("isFaceAuthOrDetectionRunning") == true) scanning() }
        }
    }
}
