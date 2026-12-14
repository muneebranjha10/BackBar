package com.backbar.crystal.xposed.navbar

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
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

/**
 * Draw a visual-only pill in the existing shade WINDOW's overlay (after its
 * children). The native panel can be clipped or translated independently of
 * that window. Never alter its visibility, input, insets or authentication.
 */
internal object LockscreenHomeIndicator {
    private const val TAG = "LiquidBarLockPill"
    private const val PANEL = "com.android.systemui.shade.NotificationPanelView"
    private const val CONTROLLER = PANEL + "Controller"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private val main = Handler(Looper.getMainLooper())
    private var rootRef: WeakReference<View>? = null
    private var panelRef: WeakReference<Any>? = null
    private var pill: Indicator? = null
    private var observer: ViewTreeObserver? = null
    private var lastReason = ""
    private var navigationMode = -1
    private val displaySize = Point()
    private val location = IntArray(2)
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        Guard.run(TAG, Unit) { update() }
        true
    }

    fun install(): Int {
        var hooks = 0
        val rootType = HookEnv.findClass(ROOT)
        hooks += rootType.hookAllAfter("onAttachedToWindow") { chain, _ ->
            val v = chain.thisObject as? View ?: return@hookAllAfter
            v.post { attach(v) }
        }
        // Also discover from onDraw if the root was already attached.
        hooks += rootType.hookAllAfter("onDraw") { chain, _ ->
            val v = chain.thisObject as? View ?: return@hookAllAfter
            if (rootRef?.get() !== v && v.isAttachedToWindow) v.post { attach(v) }
        }
        hooks += HookEnv.findClass(PANEL).hookAllAfter("dispatchDraw") { chain, _ ->
            val v = chain.thisObject as? View ?: return@hookAllAfter
            val controller = v.field("mTouchHandler").field("this\$0")
            if (controller != null && panelRef?.get() !== controller) {
                panelRef = WeakReference(controller)
                v.post { discoverRoot(v); update() }
            }
        }
        val controller = HookEnv.findClass(CONTROLLER)
        for (name in listOf("setBouncerShowing", "setDozing", "setViewMode", "resetViews")) {
            hooks += controller.hookAllAfter(name) { chain, _ ->
                val owner = chain.thisObject ?: return@hookAllAfter
                panelRef = WeakReference(owner)
                val v = owner.field("mView") as? View
                v?.post { discoverRoot(v); update() }
            }
        }
        val keyguard = HookEnv.findClass("com.android.systemui.statusbar.policy.KeyguardStateControllerImpl")
        for (name in listOf("notifyKeyguardState", "notifyKeyguardGoingAway", "update")) {
            hooks += keyguard.hookAllAfter(name) { _, _ -> refresh() }
        }
        DozeTracker.addListener { refresh() }
        Log.i(TAG, "Installed hooks=" + hooks)
        return hooks
    }

    private fun discoverRoot(v: View) {
        var ancestor: View? = v
        while (ancestor != null) {
            if (ancestor.javaClass.name == ROOT) {
                attach(ancestor)
                return
            }
            ancestor = ancestor.parent as? View
        }
        val root = v.rootView
        if (root.javaClass.name == ROOT) attach(root)
    }

    private fun attach(root: View) {
        if (!root.isAttachedToWindow || root.display?.displayId != 0) return
        if (rootRef?.get() === root && pill != null) return
        detach()
        rootRef = WeakReference(root)
        navigationMode = readNavigationMode(root)
        pill = Indicator().apply { setVisible(false, false) }
        root.overlay.add(pill!!)
        observer = root.viewTreeObserver
        observer?.addOnPreDrawListener(preDraw)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                if (rootRef?.get() === v) detach()
            }
        })
        Log.i(TAG, "Attached to shade window " + root.width + "x" + root.height)
        update()
    }

    private fun detach() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observer = null
        pill?.let { rootRef?.get()?.overlay?.remove(it) }
        pill = null
        rootRef = null
        lastReason = ""
    }

    private fun report(reason: String) {
        if (reason == lastReason) return
        lastReason = reason
        Log.i(TAG, reason)
    }

    @Suppress("DEPRECATION")
    private fun update() {
        val root = rootRef?.get() ?: return
        val indicator = pill ?: return
        fun hide(reason: String) {
            if (indicator.isVisible) indicator.setVisible(false, false)
            report(reason)
        }
        if (!GlassConfig.enabled || !ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false)) {
            hide("Hidden: nav bar toggle or master disabled"); return
        }
        if (!root.isAttachedToWindow || !root.isShown || root.windowVisibility != View.VISIBLE ||
            root.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) {
            hide("Hidden: shade window not visible"); return
        }
        val controller = panelRef?.get()
        val keyguard = controller.field("mKeyguardStateController")
        if (controller == null || keyguard == null) {
            hide("Hidden: awaiting panel controller"); return
        }
        if (controller.field("mBarState") != 1 || keyguard.field("mShowing") != true ||
            keyguard.field("mOccluded") != false || keyguard.field("mKeyguardGoingAway") != false ||
            keyguard.field("mKeyguardFadingAway") != false) {
            hide("Hidden: not on active keyguard (state=" + controller.field("mBarState") + ")"); return
        }
        if (DozeTracker.isDozing || controller.field("mDozing") != false ||
            controller.field("mBouncerShowing") != false ||
            keyguard.field("mPrimaryBouncerShowing") != false || root.field("mBouncerShowing") == true) {
            hide("Hidden: AOD or authentication UI"); return
        }
        if (controller.field("mQsController").call("getExpanded") == true) {
            hide("Hidden: quick settings expanded"); return
        }
        val display = root.display ?: return
        display.getRealSize(displaySize)
        // The previous panel-local test misclassified hidden handle layers.
        // Do not use it to suppress this independent lockscreen indicator.
        if (navigationMode == 0) { hide("Hidden: three-button navigation"); return }
        root.getLocationOnScreen(location)
        val availableBottom = minOf(root.height, displaySize.y - location[1])
        val availableWidth = minOf(displaySize.x, root.width)
        val box = PillGeometry.calculateKeyguard(minOf(displaySize.x, displaySize.y),
            availableWidth, availableBottom)
        if (box == null) { hide("Hidden: window geometry unavailable"); return }
        val width = (box.right - box.left).toInt()
        val height = (box.bottom - box.top).toInt()
        val margin = (availableBottom - box.bottom).toInt()
        val center = displaySize.x / 2 - location[0]
        val left = (center - width / 2).coerceIn(0, (root.width - width).coerceAtLeast(0))
        val bottom = availableBottom - margin
        val top = bottom - height
        if (top < 0 || bottom > root.height || width <= 0 || height <= 0) {
            hide("Hidden: invalid capsule bounds"); return
        }
        if (indicator.bounds.left != left || indicator.bounds.top != top ||
            indicator.bounds.right != left + width || indicator.bounds.bottom != bottom) {
            indicator.setBounds(left, top, left + width, bottom)
            indicator.invalidateSelf()
        }
        if (!indicator.isVisible) indicator.setVisible(true, false)
        report("VISIBLE: " + width + "x" + height + " at " + left + "," + top)
    }

    private class Indicator : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66000000
            style = Paint.Style.STROKE
        }
        private val rect = RectF()
        private var drawn = false
        override fun draw(canvas: Canvas) {
            if (!isVisible || bounds.isEmpty) { drawn = false; return }
            rect.set(bounds)
            val radius = rect.height() / 2f
            canvas.drawRoundRect(rect, radius, radius, paint)
            rim.strokeWidth = maxOf(1f, rect.height() * .08f)
            canvas.drawRoundRect(rect, radius, radius, rim)
            if (!drawn) {
                drawn = true
                Log.i(TAG, "DRAWN on shade window overlay")
            }
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun readNavigationMode(root: View): Int = runCatching {
        android.provider.Settings.Secure.getInt(root.context.contentResolver, "navigation_mode", -1)
    }.getOrDefault(-1)

    fun refresh() {
        main.post {
            rootRef?.get()?.let { navigationMode = readNavigationMode(it) }
            Guard.run(TAG, Unit) { update() }
            rootRef?.get()?.postInvalidateOnAnimation()
        }
    }
}
