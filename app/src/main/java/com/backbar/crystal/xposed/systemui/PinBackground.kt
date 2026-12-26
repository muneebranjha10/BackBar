package com.backbar.crystal.xposed.systemui

import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import java.lang.ref.WeakReference

internal object PinBackgroundPolicy {
    fun dim(visible: Boolean, ios: Boolean, sameWindow: Boolean, fullSize: Boolean) =
        visible && ios && sameWindow && fullSize


    fun window(visible: Boolean, sameWindow: Boolean, amount: Float) =
        visible && sameWindow && amount.isFinite() && amount > 0f

    fun subtle(amount: Float): Float = if (amount.isFinite()) amount.coerceIn(0f,1f)*.22f else 0f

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
    private var reduced = false
    private var replaying = false
    private var softened = WeakReference<View>(null)
    private var shaded = WeakReference<View>(null)
    private val shade = ColorDrawable(0x19000000)
    private var prior = 1f
    private var applied = 1f

    // Ask Samsung to render a lighter version of its live wallpaper blur.
    // The effect stays behind all digits and the emergency button.
    private fun soften(window: ViewGroup) {
        val owner = helper.get() ?: return
        if (replaying || owner.field("bouncerContainer") !== window) return
        replaying = true
        try {
            val apply = owner.javaClass.getDeclaredMethod(APPLY, java.lang.Float.TYPE,
                java.lang.Boolean.TYPE).apply { isAccessible = true }
            apply.invoke(owner, PinBackgroundPolicy.subtle(amount), white)
            reduced = true
        } finally { replaying = false }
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
                        reduced = false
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
                    if (captured.get() !== layer || kind != "BOUNCER") restoreLayer()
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
        if (reduced && window != null && window.rootView === panel.rootView &&
            PinBackgroundPolicy.window(panel.isShown, true, amount)) {
            runCatching { soften(window) }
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
            target.background = shade
            shaded = WeakReference(target)
        }
        if (!reduced && window != null && PinBackgroundPolicy.window(visible,
                window.rootView === panel.rootView, amount)) {
            runCatching { soften(window) }
        }
        val layer = captured.get()
        if (layer == null || !PinBackgroundPolicy.capture(visible,
                layer.isAttachedToWindow && layer.display?.displayId == 0,
                captureOwned, captureType)) {
            restoreLayer()
            return
        }
        if (softened.get() !== layer) {
            restoreLayer()
            softened = WeakReference(layer)
            prior = layer.transitionAlpha
        } else if (layer.transitionAlpha != applied) prior = layer.transitionAlpha
        applied = prior * .28f
        if (layer.transitionAlpha != applied) layer.transitionAlpha = applied
    }

    private fun restoreShade() {
        val target = shaded.get() ?: return
        shaded.clear()
        if (target.background === shade) target.background = null
    }

    private fun restoreLayer() {
        val layer = softened.get() ?: return
        softened.clear()
        if (layer.transitionAlpha == applied) layer.transitionAlpha = prior
    }

    fun end(panel: ViewGroup) {
        if (active.get() !== panel) return
        active.clear()
        runCatching { restoreShade() }
        runCatching { restoreLayer() }
        if (!reduced) return
        reduced = false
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
