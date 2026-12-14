package com.backbar.crystal.xposed.navbar

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.view.View
import android.view.WindowInsets
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.DozeTracker
import com.backbar.crystal.xposed.systemui.GlassConfig
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Visual-only keyguard home indicator for the verified Samsung NotificationPanelView.
 * No new window, touch interception, authentication change or screen capture.
 */
internal object LockscreenHomeIndicator {
    private const val PANEL = "com.android.systemui.shade.NotificationPanelView"
    private const val CONTROLLER = PANEL + "Controller"
    private val views = WeakHashMap<View, Boolean>()
    private var activePanel: WeakReference<View>? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x45000000 }
    private val rect = RectF()
    private val location = IntArray(2)
    private val displaySize = Point()
    private var logged = false

    fun install(): Int {
        val panel = HookEnv.findClass(PANEL) ?: return 0
        var hooks = panel.hookAllAfter("dispatchDraw") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@hookAllAfter
            views[view] = true
            activePanel = WeakReference(view)
            Guard.run("LockscreenHomeIndicator.draw", Unit) { draw(view, canvas) }
        }
        val controller = HookEnv.findClass(CONTROLLER)
        for (name in listOf("setBouncerShowing", "setDozing", "setViewMode", "resetViews")) {
            hooks += controller.hookAllAfter(name) { _, _ -> refresh() }
        }
        hooks += HookEnv.findClass(CONTROLLER + "\$StatusBarStateListener")
            .hookAllAfter("onStateChanged") { _, _ -> refresh() }
        DozeTracker.addListener { refresh() }
        HookEnv.log("LockscreenHomeIndicator: installed hooks=" + hooks)
        return hooks
    }

    @Suppress("DEPRECATION")
    private fun draw(v: View, canvas: Canvas) {
        if (!GlassConfig.enabled || !ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false) ||
            DozeTracker.isDozing || !v.isShown || !v.isAttachedToWindow ||
            v.windowVisibility != View.VISIBLE || v.alpha <= 0f ||
            v.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        val controller = v.field("mTouchHandler").field("this\$0") ?: return
        if (controller.field("mView") !== v || controller.field("mBarState") != 1 ||
            controller.field("mBouncerShowing") != false || controller.field("mDozing") != false) return
        val keyguard = controller.field("mKeyguardStateController") ?: return
        if (keyguard.field("mShowing") != true || keyguard.field("mOccluded") != false ||
            keyguard.field("mPrimaryBouncerShowing") != false ||
            keyguard.field("mKeyguardGoingAway") != false ||
            keyguard.field("mKeyguardFadingAway") != false) return
        if (controller.field("mQsController").call("getExpanded") == true) return
        val display = v.display ?: return
        if (display.displayId != 0) return
        display.getRealSize(displaySize)
        if (displaySize.x <= 0 || displaySize.y <= 0) return
        val density = v.resources.displayMetrics.density
        val tappable = v.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.tappableElement())?.bottom ?: 0
        if (tappable > 20f * density) return // Leave three-button navigation untouched.
        v.getLocationOnScreen(location)
        val panelBottom = location[1] + v.height
        if (kotlin.math.abs(panelBottom - displaySize.y) > 48f * density) return
        if (IosNavBar.hasVisibleBottomHandle(displaySize.y, density)) return
        val box = PillGeometry.calculate(minOf(displaySize.x, displaySize.y),
            displaySize.x, v.height, false) ?: return
        val width = box.right - box.left
        val height = box.bottom - box.top
        val center = displaySize.x / 2f - location[0]
        val bottom = minOf(v.height.toFloat(), displaySize.y.toFloat() - location[1]) -
            (v.height - box.bottom)
        rect.set(center - width / 2f, bottom - height, center + width / 2f, bottom)
        if (rect.left < 0f || rect.right > v.width || rect.top < 0f || rect.bottom > v.height) return
        val panelAlpha = (v.field("mCurrentPanelAlpha") as? Int ?: 255).coerceIn(0, 255)
        if (panelAlpha == 0) return
        paint.alpha = panelAlpha
        shadow.alpha = (69 * panelAlpha / 255)
        // Use an opaque adaptive white capsule on keyguard. No secure wallpaper
        // or notification pixels are sampled; the unlocked glass style is unchanged.
        canvas.save()
        try {
            canvas.translate(0f, density * .65f)
            canvas.drawRoundRect(rect, height / 2f, height / 2f, shadow)
        } finally { canvas.restore() }
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)
        if (!logged) {
            logged = true
            HookEnv.log("LockscreenHomeIndicator: APPLIED on native keyguard panel")
        }
    }

    fun refresh() {
        activePanel?.get()?.postInvalidateOnAnimation()
        views.keys.toList().forEach { it.postInvalidateOnAnimation() }
        if (!ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false)) logged = false
    }
}
