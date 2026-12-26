package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import com.backbar.crystal.xposed.hook.*
import java.util.WeakHashMap

/** One UI owns the window, content, interruption policy, timeouts and RemoteInput.
 * Only transform the recording canvas. Never change the row's native hit bounds. */
internal object LiquidBanners {
    private val arrivals = BannerMotion()
    private val starts = WeakHashMap<View, Long>()
    private val lenses = WeakHashMap<View, Lens>()
    private var phase = 1f
    private var painting: View? = null
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val box = RectF()

    private fun enabled() = GlassConfig.enabled && GlassConfig.headsUp && !DozeTracker.isDozing
    private fun banner(row: View) = enabled() && row.isAttachedToWindow &&
        row.display?.displayId == 0 && row.field("mOnKeyguard") != true &&
        row.parent.field("mStatusBarState") == 0 && row.call("isHeadsUpAnimatingAway") != true &&
        (row.call("isPinned") == true || (IosNotificationCards.headsUp(row) &&
            row.parent.field("mIsExpanded") == false))

    fun install(): Int {
        val type = HookEnv.findClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow")
            ?: return 0
        var hooks = type.hookAll("dispatchDraw") { chain ->
            val row = chain.thisObject as? View ?: return@hookAll chain.proceed()
            val c = chain.args.firstOrNull() as? Canvas ?: return@hookAll chain.proceed()
            if (!c.isHardwareAccelerated || Looper.myLooper() != Looper.getMainLooper())
                return@hookAll chain.proceed()
            val old = painting
            val prior = phase
            val save = c.save()
            try {
                painting = null
                Guard.run("LiquidBanners.draw", Unit) {
                    if (banner(row)) {
                        painting = row
                        transform(row, c)
                    } else if (enabled() && starts.containsKey(row) &&
                        row.call("isHeadsUpAnimatingAway") == true && row.field("mOnKeyguard") != true) {
                        val remain = (row.field("mAppearAnimationFraction") as? Float) ?: 1f
                        if (remain in 0f..1f) {
                            val f = NotificationSpring.progress(remain)
                            c.scale(.16f + .84f*f, .1f + .9f*f, row.width*(.18f+.32f*f), 0f)
                        }
                    } else if (starts.remove(row) != null) clear(row)
                }
                chain.proceed()
            } finally {
                c.restoreToCount(save)
                painting = old
                phase = prior
            }
        }
        // Samsung's performClick checks work/private profiles first. Only
        // handle the subsequent row-body click, never a child action.
        val clicker = HookEnv.findClass("com.android.systemui.statusbar.notification.NotificationClicker")
        hooks += clicker.hookAll("onClick") { chain ->
            val row = chain.args.firstOrNull() as? View
            if (row != null && type.isInstance(row) && Looper.myLooper() == Looper.getMainLooper() &&
                Guard.run("LiquidBanners.expand", false) { expand(row) }) null else chain.proceed()
        }
        val base = HookEnv.findClass("com.android.systemui.statusbar.notification.row.ActivatableNotificationView")
        hooks += base.hookAllBefore("onDetachedFromWindow") { chain ->
            val row = chain.thisObject as? View ?: return@hookAllBefore
            if (starts.remove(row) != null) clear(row)
        }
        return hooks
    }

    private fun clear(row: View) {
        for (name in listOf("mBackgroundNormal", "mBackgroundNormalEffect")) {
            val bg = row.field(name) as? View ?: continue
            lenses.remove(bg)?.release()
            bg.invalidate()
        }
    }

    // Delegate to the same visible control the user could press. Do not
    // traverse hidden templates, synthesize actions, or send pending intents.
    private fun expand(row: View): Boolean {
        if (!row.isShown || row.call("areGutsExposed") == true ||
            row.field("mExpandAnimationRunning") == true || row.call("isHeadsUpAnimatingAway") == true)
            return false
        val locked = row.field("mOnKeyguard") == true || row.parent.field("mStatusBarState") == 1
        if (locked) {
            if (!LockNotificationStack.configured() || DozeTracker.isDozing ||
                PinKeyMotion.showingPanel() || row.call("shouldShowPublic") != false) return false
        } else if (!banner(row)) return false
        val content = row.call("getShowingLayout") ?: return false
        if (content !== row.field("mPrivateLayout") || content.field("mExpandedChild") == null) return false
        val buttons = row.call("getExpandButtons") as? Iterable<*> ?: return false
        val button = buttons.filterIsInstance<View>().firstOrNull {
            it.isShown && it.isEnabled && it.isClickable && it.hasOnClickListeners() &&
                it.alpha > .1f && it.getGlobalVisibleRect(Rect()) && it !== row
        } ?: return false
        if (!BannerMotion.canExpand(row.field("mShowingPublic") == false,
                row.call("isSummaryWithChildren") == true,
                row.call("isShowingExpanded") == true || row.field("mExpandedWhenPinned") == true ||
                    row.field("mUserExpanded") == true || content.field("mVisibleType") == 1,
                content.field("mRemoteInputVisible") == true, button.isEnabled)) return false
        return button.performClick()
    }

    private fun transform(row: View, c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val start = starts.getOrPut(row) {
            (row.field("mBackgroundNormal") as? View)?.invalidate()
            (row.field("mBackgroundNormalEffect") as? View)?.invalidate()
            if (arrivals.start(now) && ValueAnimator.areAnimatorsEnabled()) now else -1L
        }
        phase = if (start < 0L || row.isPressed || row.field("mPrivateLayout").field("mRemoteInputVisible") == true)
            1f else ((now-start)/BannerMotion.DURATION.toFloat()).coerceIn(0f, 1f)
        if (phase >= 1f) {
            if (start >= 0) {
                starts[row] = -1L
                (row.field("mBackgroundNormal") as? View)?.invalidate()
                (row.field("mBackgroundNormalEffect") as? View)?.invalidate()
            }
            return
        }
        val style = GlassConfig.notificationStyle
        val d = row.resources.displayMetrics.density
        val spring = BannerMotion.spring(phase)
        val h = (row.field("mActualHeight") as? Int ?: row.height).coerceIn(0, row.height)
        c.translate(0f, (spring-1f) * (if (style == 3) 36f else 23f)*d)
        c.scale(BannerMotion.width(style, phase), 1f + (spring-1f)*.23f, row.width*.5f, h*.5f)
        row.postInvalidateOnAnimation()
        if (style != 0) {
            (row.field("mBackgroundNormal") as? View)?.postInvalidateOnAnimation()
            (row.field("mBackgroundNormalEffect") as? View)?.postInvalidateOnAnimation()
        }
    }

    fun painting(row: View) = row === painting && enabled()

    // Called on the native background display list, underneath all controls.
    fun material(v: View, row: View, c: Canvas, bounds: Rect): Int {
        if (!banner(row) || bounds.isEmpty || !v.isShown || v.isPressed || row.isPressed) return -1
        if (v !== row.field("mBackgroundNormal") &&
            (row.field("mBackgroundNormal") as? View)?.let { it.isShown && it.alpha > .95f } == true)
            return -1
        val d = v.resources.displayMetrics.density
        val r = StackContinuity.radius(bounds.width(), bounds.height(), v.field("mCornerRadii") as? FloatArray, 26f*d)
        val lens = lenses.getOrPut(v) { Lens(v) }
        val blurred = lens.paint(c, bounds, r, d)
        return c.saveLayerAlpha(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(),
            bounds.bottom.toFloat(), if (blurred) 139 else 210)
    }

    fun rim(v: View, c: Canvas, bounds: Rect) {
        val d = v.resources.displayMetrics.density
        val style = GlassConfig.notificationStyle
        val r = StackContinuity.radius(bounds.width(), bounds.height(), v.field("mCornerRadii") as? FloatArray, 26f*d)
        box.set(bounds)
        box.inset(.55f*d, .55f*d)
        if (box.isEmpty) return
        val w = box.width()
        val h = box.height()
        val p = phase.coerceIn(0f,1f)
        val s = c.save()
        try {
            shape.reset()
            shape.addRoundRect(box, r, r, Path.Direction.CW)
            c.clipPath(shape)
            brush.style = Paint.Style.FILL
            brush.shader = LinearGradient(0f, box.top, 0f, box.bottom,
                0x22ffffff, 0x06ffffff, Shader.TileMode.CLAMP)
            c.drawPath(shape, brush)
            if (style == 1) {
                for (i in 0..2) {
                    val y = box.bottom - h*(.06f+i*.045f)
                    val wave = Path()
                    wave.moveTo(box.left, y)
                    wave.cubicTo(box.left+w*.3f, y-h*(1.08f-p), box.left+w*.62f,
                        y+h*(1.14f-p), box.right, y-h*.14f)
                    brush.shader = null
                    brush.style = Paint.Style.STROKE
                    brush.strokeWidth = d*(1.4f + (1-p)*3)
                    brush.color = when (i) { 0 -> 0x665fecff; 1 -> 0x607890ff; else -> 0x56ff92e1 }
                    c.drawPath(wave, brush)
                }
            } else if (style == 3 && p < 1f) {
                brush.shader = null
                brush.color = Color.argb((105*(1-p)).toInt(), 205, 243, 255)
                for (i in 1..4) c.drawCircle(box.centerX() + (i-2.5f)*p*w*.29f,
                    box.bottom-h*p*(.18f+.11f*(i%2)), (6f-4f*p)*d, brush)
            }
            brush.style = Paint.Style.STROKE
            brush.strokeWidth = if (style == 2) 1.65f*d else d
            brush.shader = LinearGradient(box.left, box.top, box.right, box.bottom,
                intArrayOf(0xccffffff.toInt(), 0x18ffffff,
                    if (style == 2) 0xad66deff.toInt() else 0x88ffffff.toInt(), 0x26ffffff, 0xaeffffff.toInt()),
                null, Shader.TileMode.CLAMP)
            c.drawPath(shape, brush)
        } finally {
            brush.shader = null
            c.restoreToCount(s)
        }
    }

    private class Lens(v: View) {
        private val wm = v.context.getSystemService(WindowManager::class.java)
        private val drawable = v.call("getViewRootImpl").call("createBackgroundBlurDrawable") as? Drawable
        private var last = 0
        fun release() {
            drawable.call("setBlurRadius", 0)
            drawable?.setVisible(false, false)
            last = 0
        }
        fun paint(canvas: Canvas, bounds: Rect, radius: Float, density: Float): Boolean {
            val blur = drawable ?: return false
            if (wm?.isCrossWindowBlurEnabled != true) {
                if (last > 0) release()
                return false
            }
            blur.bounds = bounds
            val px = (19f*density).toInt()
            if (last != px) {
                blur.setVisible(true, false)
                blur.call("setBlurRadius", px)
                last = px
            }
            blur.call("setCornerRadius", radius)
            blur.draw(canvas)
            return true
        }
    }
}
