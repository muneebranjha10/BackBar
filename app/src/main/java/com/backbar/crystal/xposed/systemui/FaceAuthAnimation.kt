package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.view.animation.LinearInterpolator
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.ui.components.FaceAuthGlyph
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference

/** Read-only cosmetic observer. Never changes biometric decisions, credentials, or lock state. */
internal object FaceAuthAnimation {
    private const val MONITOR = "com.android.keyguard.KeyguardUpdateMonitor"
    private val main = Handler(Looper.getMainLooper())
    private var host = WeakReference<View>(null)
    private var owner = WeakReference<View>(null)
    private var glyph: GlyphDrawable? = null
    private var animator: ValueAnimator? = null
    private var phase = 0 // hidden, scanning, confirmed success, reverse
    private var monitor = WeakReference<Any>(null)
    private val expire = Runnable { clear() }
    private val stop = Runnable { if (phase == 1) reverseAndHide() }
    private val validate = object : Runnable {
        override fun run() {
            val v = owner.get()
            val h = host.get()
            if (v == null || h == null || !h.isShown || !h.isAttachedToWindow || !allowed(v) || !v.isAttachedToWindow || !v.isShown) {
                clear()
                return
            }
            Guard.run("FaceAuthAnimation.place", Unit) { place(v) }
            main.postDelayed(this, 100L)
        }
    }

    private fun enabled() = GlassConfig.enabled && !DozeTracker.isDozing &&
        ModulePrefs.boolean(PrefKeys.FACE_AUTH_ANIMATION, false)

    private fun allowed(v: View): Boolean = enabled() && runCatching {
        v.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true &&
            v.context.getSystemService(PowerManager::class.java)?.isInteractive == true
    }.getOrDefault(false)

    fun install(): Int {
        val cls = HookEnv.findClass(MONITOR)
        // Use only explicit accepted FACE success. No generic unlock/fingerprint callbacks.
        val successHooks = cls.hookAllAfter("onFaceAuthenticated") { chain, _ ->
            val instance = chain.thisObject
            val user = chain.args.firstOrNull() as? Int ?: return@hookAllAfter
            event("success") {
                if (instance.call("getIsFaceAuthenticated") == true &&
                    instance.call("getUserCanSkipBouncer", user) == true) confirmed()
            }
        }
        if (successHooks == 0) return 0
        var count = successHooks
        for (method in listOf("setFaceRunningState","notifyFaceRunningStateChanged")) {
            count += cls.hookAllAfter(method) { chain, _ ->
                val instance = chain.thisObject
                event("running") {
                    monitor = WeakReference(instance)
                    when (instance.call("isFaceDetectionRunning")) {
                        true -> scanning()
                        false -> { main.removeCallbacks(stop); main.postDelayed(stop, 120L) }
                    }
                }
            }
        }
        count += cls.hookAllAfter("handleFaceAcquired") { chain, _ ->
            val instance = chain.thisObject
            event("acquired") {
                monitor = WeakReference(instance)
                if (instance.call("isFaceDetectionRunning") == true) scanning()
            }
        }
        for (method in listOf("handleFaceAuthFailed","handleFaceError")) {
            count += cls.hookAllAfter(method) { _, _ -> event("failed") { reverseAndHide() } }
        }
        for (method in listOf("handleStartedGoingToSleep",
                "handleFinishedGoingToSleep","handleUserSwitching")) {
            count += cls.hookAllAfter(method) { _, _ -> event("reset") { clear() } }
        }
        // Discover only the actual native lockscreen host. Do not add a new window.
        val status = HookEnv.findClass("com.android.keyguard.KeyguardStatusView")
        count += status.hookAllAfter("onFinishInflate") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            event("host") { host = WeakReference(view) }
        }
        count += status.hookAllAfter("onLayout") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            event("host") {
                host = WeakReference(view)
                if (phase == 0 && monitor.get()?.call("isFaceDetectionRunning") == true) scanning()
            }
        }
        count += status.hookAllAfter("onDetachedFromWindow") { chain, _ ->
            val view = chain.thisObject
            event("detach") { if (host.get() === view) { clear(); host.clear() } }
        }
        DozeTracker.addListener(::refresh)
        return count
    }

    private fun event(tag: String, body: () -> Unit) {
        val run = Runnable { Guard.run("FaceAuthAnimation."+tag, Unit) { body() } }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else main.post(run)
    }

    private fun place(root: View) {
        val d = glyph ?: return
        val h = host.get() ?: return
        val density = root.resources.displayMetrics.density
        val size = (42*density).toInt().coerceAtLeast(1)
        val rootPos = IntArray(2)
        val hostPos = IntArray(2)
        root.getLocationOnScreen(rootPos)
        h.getLocationOnScreen(hostPos)
        // Just above the clock/status content, below the status bar/cutout.
        val inset = root.rootWindowInsets?.getInsetsIgnoringVisibility(
            android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout())?.top ?: 0
        val top = maxOf(inset + (6*density).toInt(), hostPos[1]-rootPos[1]-size-(6*density).toInt())
        val left = (root.width-size)/2
        if (left < 0 || top+size > root.height) return
        d.setBounds(left,top,left+size,top+size)
    }

    private fun ensureGlyph(): Boolean {
        val h = host.get() ?: return false
        if (!h.isAttachedToWindow || !h.isShown || !allowed(h)) return false
        val root = h.rootView
        if (!root.isAttachedToWindow || root.width <= 0 || root.height <= 0) return false
        if (glyph != null && owner.get() === root) return true
        clear()
        owner = WeakReference(root)
        glyph = GlyphDrawable()
        glyph?.let { root.overlay.add(it) }
        place(root)
        main.post(validate)
        return true
    }

    private fun scanning() {
        main.removeCallbacks(stop)
        if (phase == 2 || !ensureGlyph()) return
        if (phase == 1) return
        animator?.cancel()
        main.removeCallbacks(expire)
        phase=1
        val d=glyph ?: return
        // The ZIP recommends driving progress during a scan. Stay below the
        // check-mark threshold so scanning can never imply authentication.
        if (ValueAnimator.areAnimatorsEnabled()) {
            animator=ValueAnimator.ofFloat(0f,.20f).apply {
                duration=650L
                repeatMode=ValueAnimator.REVERSE
                repeatCount=ValueAnimator.INFINITE
                interpolator=LinearInterpolator()
                addUpdateListener { d.progress=it.animatedValue as Float }
                start()
            }
        }
        main.removeCallbacks(expire)
        main.postDelayed(expire,8000L)
    }

    private fun confirmed() {
        if (phase == 2 || !ensureGlyph()) return
        phase=2
        main.removeCallbacks(stop)
        main.removeCallbacks(expire)
        animator?.cancel()
        val d=glyph ?: return
        if (ValueAnimator.areAnimatorsEnabled()) {
            animator=ValueAnimator.ofFloat(d.progress,1f).apply {
                duration=(500f*(1f-d.progress)).toLong().coerceAtLeast(1L)
                interpolator=LinearInterpolator()
                addUpdateListener { d.progress=it.animatedValue as Float }
                start()
            }
        } else d.progress=1f
        main.postDelayed(expire,800L)
    }

    private fun reverseAndHide() {
        if (phase != 1) return
        val d = glyph ?: return clear()
        phase = 3
        animator?.cancel()
        main.removeCallbacks(expire)
        if (!ValueAnimator.areAnimatorsEnabled()) { clear(); return }
        animator = ValueAnimator.ofFloat(d.progress, 0f).apply {
            duration = 200L
            interpolator = LinearInterpolator()
            addUpdateListener { d.progress = it.animatedValue as Float }
            start()
        }
        main.postDelayed(expire, 200L)
    }

    private fun clear() {
        main.removeCallbacks(expire); main.removeCallbacks(stop); main.removeCallbacks(validate)
        animator?.cancel(); animator=null
        glyph?.let { owner.get()?.overlay?.remove(it) }
        glyph=null; owner.clear(); phase=0
    }

    fun refresh() { event("refresh") { if (!enabled()) clear() } }

    private class GlyphDrawable : Drawable() {
        private val face = FaceAuthGlyph()
        var progress=0f
            set(value) { field=value; invalidateSelf() }
        override fun draw(canvas: Canvas) {
            val b=bounds
            val size=minOf(b.width(),b.height())*.70f
            if (size<=0f) return
            val saved=canvas.save()
            canvas.translate(b.exactCenterX()-size/2f,b.exactCenterY()-size/2f)
            canvas.scale(size/172f,size/172f)
            face.draw(canvas,progress)
            canvas.restoreToCount(saved)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Android")
        override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
}
