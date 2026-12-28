package com.backbar.crystal.xposed.systemui

import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import java.lang.ref.WeakReference

internal object PinBackgroundPolicy {
    // The wallpaper lifts slightly during the first quarter second.
    fun shadeAlpha(elapsedMs: Long): Int {
        val t = (elapsedMs / 260f).coerceIn(0f, 1f)
        return (56f - 14f * t * t * (3f - 2f * t) + .5f).toInt()
    }

    fun dim(visible: Boolean, ios: Boolean, sameWindow: Boolean, fullSize: Boolean) =
        visible && ios && sameWindow && fullSize


    fun window(visible: Boolean, sameWindow: Boolean, amount: Float) =
        visible && sameWindow && amount.isFinite() && amount > 0f

    fun capture(visible: Boolean, sameScreen: Boolean, bouncer: Boolean, type: String?) =
        visible && sameScreen && bouncer && type == "BOUNCER"
}

/**
 * Samsung uses either a live window effect or a blurred wallpaper drawable
 * in another window. Keep its tint, window flags, and all key materials intact.
 * Observe only Samsung's visual callbacks on the main thread.
 */
internal object PinBackground {
    private const val WINDOW = "com.android.systemui.shade.SecNotificationShadeWindowControllerHelperImpl"
    private const val CAPTURE = "com.android.systemui.blur.ui.viewbinder.SecCapturedBlurContainerBinder"
    private const val LAYER = "com.android.systemui.statusbar.phone.CapturedBlurContainer"
    private const val APPLY = "applyBouncerWindowBlur"
    private var active = WeakReference<ViewGroup>(null)
    private var helper = WeakReference<Any>(null)
    private var host = WeakReference<ViewGroup>(null)
    private var captured = WeakReference<View>(null)
    private var captureOwned = false
    private var captureType: String? = null
    private var amount = 0f
    private var white = false
    private var cleared = false
    private var replaying = false
    private var clipped = WeakReference<View>(null)
    private var shaded = WeakReference<View>(null)
    private val shade = ColorDrawable(android.graphics.Color.BLACK)
    private var shadeStart = 0L
    private var prior: Rect? = null
    private val empty = Rect()
    private val current = Rect()
    private val clearEffect by lazy {
        runCatching {
            View::class.java.getMethod("semSetBlurInfo", Class.forName("android.view.SemBlurInfo"))
        }.getOrNull()
    }

    fun install() {
        runCatching installWindow@{
            HookEnv.findClass(WINDOW).hookAllAfter(APPLY) { chain, _ ->
                if (!replaying && Looper.myLooper() == Looper.getMainLooper()) runCatching {
                    val owner = chain.thisObject ?: return@runCatching
                    val view = owner.field("bouncerContainer") as? ViewGroup ?: return@runCatching
                    val fraction = chain.args.getOrNull(0) as? Float ?: return@runCatching
                    val light = chain.args.getOrNull(1) as? Boolean ?: return@runCatching
                    if (view.isAttachedToWindow && view.display?.displayId != 0) return@runCatching
                    val changed = host.get() !== view || helper.get() !== owner ||
                        fraction != amount || light != white
                    if (changed) {
                        helper = WeakReference(owner)
                        host = WeakReference(view)
                        amount = fraction
                        white = light
                        cleared = false
                    }
                    active.get()?.let { update(it) }
                }
            }
        }
        runCatching installCapture@{
            HookEnv.findClass(CAPTURE).hookAllAfter("setFraction") { chain, _ ->
                if (Looper.myLooper() == Looper.getMainLooper()) runCatching {
                    val owner = chain.thisObject ?: return@runCatching
                    val layer = owner.field("view") as? View ?: return@runCatching
                    if (layer.javaClass.name != LAYER || layer.display?.displayId != 0) return@runCatching
                    val kind = (chain.args.getOrNull(1) as? Enum<*>)?.name
                    val showing = owner.field("bouncerShowing") == true
                    // Samsung ignores Quick Panel updates while the bouncer owns the layer.
                    if (kind != "BOUNCER" && showing) return@runCatching
                    if (captured.get() !== layer || kind != "BOUNCER") restoreClip()
                    if (captured.get() !== layer) captured = WeakReference(layer)
                    captureOwned = showing
                    captureType = kind
                    active.get()?.let { update(it) }
                }
            }
        }
    }

    fun begin(panel: ViewGroup) {
        active = WeakReference(panel)
        update(panel)
    }

    // A replacement wallpaper can reinstate the OEM blur at the same
    // fraction. Only retry on a wallpaper change, never on live animation ticks.
    fun recheck(panel: ViewGroup) {
        if (active.get() !== panel) return
        val window = host.get()
        if (cleared && window != null && window.rootView === panel.rootView &&
            PinBackgroundPolicy.window(panel.isShown, true, amount)) {
            clearEffect?.invoke(window, null as Any?)
        }
        update(panel)
    }

    fun update(panel: ViewGroup) {
        if (active.get() !== panel) return
        val visible = panel.isAttachedToWindow && panel.isShown &&
            panel.windowVisibility == View.VISIBLE && panel.display?.displayId == 0 &&
            GlassConfig.enabled && GlassConfig.pinKeyMotion && !DozeTracker.isDozing
        val window = host.get()
        val root = panel.rootView
        // Only the empty background of a full-size PIN host is eligible.
        // Leave the keys, alerts, emergency controls and OEM art above it.
        val target = window?.takeIf { it.rootView === root && it.isShown &&
            it.width == root.width && it.height == root.height } ?: panel
        val dim = PinBackgroundPolicy.dim(visible, GlassConfig.iosPin,
            target.rootView === root, root.width > 0 && root.height > 0 &&
                target.width == root.width && target.height == root.height)
        if (!dim || shaded.get() !== target) restoreShade()
        if (dim && target.background == null) {
            shadeStart = android.os.SystemClock.uptimeMillis()
            target.background = shade
            shaded = WeakReference(target)
        }
        if (dim && target.background === shade) {
            val age = android.os.SystemClock.uptimeMillis() - shadeStart
            val alpha = PinBackgroundPolicy.shadeAlpha(
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) age else 260L)
            if (alpha != shade.alpha) shade.alpha = alpha
            if (alpha > 42) panel.postInvalidateOnAnimation()
        }
        if (!cleared && window != null && PinBackgroundPolicy.window(visible,
                window.rootView === panel.rootView, amount)) {
            val method = clearEffect
            if (method != null) {
                // One UI caches the fraction. Clear once per changed request, never per frame.
                cleared = true
                runCatching { method.invoke(window, null as Any?) }.onFailure { cleared = false }
            }
        }
        val layer = captured.get()
        if (layer == null || !PinBackgroundPolicy.capture(visible,
                layer.isAttachedToWindow && layer.display?.displayId == 0,
                captureOwned, captureType)) {
            restoreClip()
            return
        }
        if (clipped.get() !== layer) {
            restoreClip()
            clipped = WeakReference(layer)
        }
        if (!layer.getClipBounds(current) || current != empty) {
            prior = layer.clipBounds
            layer.clipBounds = empty
        }
    }

    private fun restoreShade() {
        val target = shaded.get() ?: return
        shaded.clear()
        if (target.background === shade) target.background = null
    }

    private fun restoreClip() {
        val layer = clipped.get() ?: return
        clipped.clear()
        if (layer.getClipBounds(current) && current == empty) layer.clipBounds = prior
        prior = null
    }

    fun end(panel: ViewGroup) {
        if (active.get() !== panel) return
        active.clear()
        runCatching { restoreShade() }
        runCatching { restoreClip() }
        if (!cleared) return
        cleared = false
        val owner = helper.get() ?: return
        val view = host.get() ?: return
        if (!view.isAttachedToWindow || amount <= 0f) return
        // A switch to another credential screen can reuse the same window.
        // Reset the cached fraction, then let Samsung rebuild its own effect.
        replaying = true
        try {
            runCatching {
                if (owner.field("bouncerContainer") !== view) return@runCatching
                val apply = owner.javaClass.getDeclaredMethod(APPLY, java.lang.Float.TYPE, java.lang.Boolean.TYPE).apply { isAccessible = true }
                apply.invoke(owner, 0f, white)
                apply.invoke(owner, amount, white)
            }
        } finally { replaying = false }
    }
}
