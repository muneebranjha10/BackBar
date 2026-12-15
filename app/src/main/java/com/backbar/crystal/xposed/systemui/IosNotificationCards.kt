package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.Interpolator
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import java.util.WeakHashMap

/**
 * Draw the ControlCenter 2.61 material on the existing background only.
 * The native row owns content, redaction, clipping, gestures and actions.
 */
internal object IosNotificationCards {
    private const val TAG = "IosNotificationCards"
    private const val BG = "com.android.systemui.statusbar.notification.row.NotificationBackgroundView"
    private const val ACTIVATABLE = "com.android.systemui.statusbar.notification.row.ActivatableNotificationView"
    private const val ROW = "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
    private val main = Handler(Looper.getMainLooper())
    private val cards = WeakHashMap<View, Card?>()
    private val spring = Interpolator { NotificationSpring.progress(it) }
    private val xy = IntArray(2)
    private var sharedLens: BackdropV2Lens? = null
    private var lensFailed = false
    private var firstMaterial = true
    private var firstLens = true

    private class Card {
        val path = Path()
        val bounds = RectF()
        val radii = FloatArray(4)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private var density = 0f

        fun geometry(rect: Rect, radius: Float, d: Float) {
            if (bounds.left == rect.left.toFloat() && bounds.top == rect.top.toFloat() &&
                bounds.right == rect.right.toFloat() && bounds.bottom == rect.bottom.toFloat() &&
                radii[0] == radius && density == d) return
            bounds.set(rect)
            density = d
            radii.fill(radius)
            path.rewind()
            path.addRoundRect(0f, 0f, bounds.width(), bounds.height(), radius, radius, Path.Direction.CW)
            // Keep the glass visible over the native shade even without a matching wallpaper.
            fill.shader = LinearGradient(0f, 0f, 0f, bounds.height(),
                intArrayOf(0x32FFFFFF, 0x129D9D9D, 0x08000000, 0x18FFFFFF),
                floatArrayOf(0f, .24f, .82f, 1f), Shader.TileMode.CLAMP)
            edge.strokeWidth = IosNotificationGeometry.EDGE_LIT * d
            edge.shader = LinearGradient(0f, 0f, bounds.width(), bounds.height(),
                intArrayOf(0x72FFFFFF, 0x18FFFFFF, 0x0CFFFFFF, 0x42FFFFFF),
                floatArrayOf(0f, .28f, .75f, 1f), Shader.TileMode.CLAMP)
        }

        fun draw(c: Canvas, alpha: Int) {
            fill.alpha = alpha
            edge.alpha = (alpha * .86f).toInt()
            c.drawPath(path, fill)
            c.drawPath(path, edge)
        }
    }

    private fun active() = GlassConfig.enabled && GlassConfig.iosNotificationCenter && !DozeTracker.isDozing

    fun install(): Int {
        val type = HookEnv.findClass(BG) ?: return 0
        val rowType = HookEnv.findClass(ROW) ?: return 0
        val method = type.findMethod("onDraw") {
            it.declaringClass == type && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return 0
        method.intercept { chain ->
            // The OEM draw must run exactly once, outside all module canvas state.
            // It also sets the final drawable bounds, including Samsung insets.
            val result = chain.proceed()
            val view = chain.thisObject as? View ?: return@intercept result
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept result
            if (Looper.myLooper() != Looper.getMainLooper() || !canvas.isHardwareAccelerated) {
                return@intercept result
            }
            Guard.run("$TAG.paint", Unit) {
                // Remember stock rows too so enabling glass updates existing display lists.
                if (!cards.containsKey(view)) cards[view] = null
                if (active()) draw(view, canvas, rowType)
            }
            result
        } ?: return 0

        var count = 1
        val activatable = HookEnv.findClass(ACTIVATABLE)
        val interpolation = activatable?.findMethod("setCurrentAppearInterpolator") {
            it.declaringClass == activatable &&
                it.parameterTypes.contentEquals(arrayOf(Interpolator::class.java))
        }
        if (interpolation?.intercept { chain ->
            val row = chain.thisObject as? View
            if (row == null || !active() || Looper.myLooper() != Looper.getMainLooper() ||
                !rowType.isInstance(row) || row.call("isPinned") == true || row.call("isHeadsUp") == true ||
                row.call("isChildInGroup") == true || row.call("isGroupExpanded") == true ||
                chain.args.firstOrNull() == null) chain.proceed()
            else chain.proceedWithArgs { it[0] = spring }
        } != null) count++
        DozeTracker.addListener(::refresh)
        HookEnv.log("$TAG: background and spring hooks=$count")
        return count
    }

    private fun findRow(v: View, rowType: Class<*>): View? {
        var parent = v.parent
        repeat(8) {
            val next = parent as? View ?: return null
            if (rowType.isInstance(next)) return next
            parent = next.parent
        }
        return null
    }

    private fun draw(v: View, c: Canvas, rowType: Class<*>) {
        if (!v.isAttachedToWindow || !v.isShown || v.display?.displayId != 0 || v.alpha <= 0f) return
        val row = findRow(v, rowType) ?: return
        if (row.alpha <= 0f || row.field("mDrawingAppearAnimation") == true) return
        val stock = v.field("mBackground") as? Drawable ?: return
        val rect = stock.bounds
        if (!IosNotificationGeometry.visibleBounds(rect.left, rect.top, rect.right, rect.bottom,
                v.width, v.height, (v.field("mClipTopAmount") as? Number)?.toInt() ?: 0,
                (v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0)) return

        val locked = v.field("mOnKeyguard") == true || row.field("mOnKeyguard") == true
        val alpha = ((v.field("mDrawableAlpha") as? Number)?.toInt()?.takeIf { it >= 0 }
            ?: stock.alpha).coerceIn(0, 255)
        val grouped = row.call("isChildInGroup") == true || row.call("isGroupExpanded") == true ||
            row.field("mShowNoBackground") == true
        val transient = v.isPressed || row.isPressed || stock.field("mIsPressed") == true ||
            row.call("isPinned") == true || v.field("mIsPinned") == true || row.call("isHeadsUp") == true ||
            row.call("isHeadsUpAnimatingAway") == true || v.field("mExpandAnimationRunning") == true ||
            row.field("mExpandAnimationRunning") == true || row.call("isGroupExpansionChanging") == true
        if (!IosNotificationGeometry.eligible(alpha, locked, DozeTracker.isDozing, grouped, transient)) return

        val d = v.resources.displayMetrics.density
        val radius = IosNotificationGeometry.radius(rect.width().toFloat(), rect.height().toFloat(), d)
        if (radius <= 0f) return
        val card = cards[v] ?: Card().also { cards[v] = it }
        card.geometry(rect, radius, d)
        val save = c.save()
        try {
            c.translate(card.bounds.left, card.bounds.top)
            card.draw(c, alpha)
            if (firstMaterial) {
                firstMaterial = false
                HookEnv.log("$TAG: native background glass rendered")
            }
            if (!lensFailed) drawOptics(c, v, card, locked, alpha, d)
        } finally {
            c.restoreToCount(save)
        }
    }

    private fun drawOptics(c: Canvas, v: View, card: Card, locked: Boolean, alpha: Int, d: Float) {
        try {
            val frame = (if (locked) lockFrame(v) else AppShadeCover.visibleWallpaperFrame(v)) ?: return
            val b = card.bounds
            v.getLocationOnScreen(xy)
            val x = xy[0] + b.left
            val y = xy[1] + b.top
            if (x < frame.screenRect.left || y < frame.screenRect.top ||
                x + b.width() > frame.screenRect.right || y + b.height() > frame.screenRect.bottom) return
            val lens = sharedLens ?: BackdropV2Lens().also { sharedLens = it }
            // The shader masks the bevel itself. No per-row layer, path clip or second row draw.
            val drawn = lens.draw(c, card.path, frame, x, y, b.width(), b.height(), card.radii,
                minOf(8f * d, b.height() * .2f), 4f * d, continuousEdge = true, fast = true,
                opacity = .82f * alpha / 255f, dispersionOverride = .32f, clearCover = true)
            if (drawn && firstLens) {
                firstLens = false
                HookEnv.log("$TAG: wallpaper refraction rendered")
            }
        } catch (failure: Throwable) {
            // Do not compile a rejected shader again for every card or every frame.
            lensFailed = true
            sharedLens = null
            Guard.fail("$TAG.optics", failure)
        }
    }

    // Borrow only existing wallpaper textures. No wallpaper capture or
    // launcher bridge request may start from a notification draw.
    private var lockFrameTime = -1L
    private var cachedUser = -1
    private var cachedFrame: BackdropFrame? = null
    private fun lockFrame(v: View): BackdropFrame? {
        val root = v.rootView
        if (root.width <= 0 || root.height <= root.width) return null
        val user = v.context.call("getUserId") as? Int ?: return null
        val time = v.drawingTime
        if (time > 0 && lockFrameTime == time && cachedUser == user) return cachedFrame
        lockFrameTime = time
        cachedUser = user
        cachedFrame = null
        // Some Samsung engines never pass through CanvasEngine. Reuse the
        // cover's verified crop if it is available for this display.
        if (GlassConfig.homeCoverGlass) {
            val preview = HomeLockWallpaper.preview(user)
            if (preview != null && preview.width.toLong() * root.height / root.width in
                (preview.height - 2L)..(preview.height + 2L)) {
                root.getLocationOnScreen(xy)
                val bounds = Rect(xy[0], xy[1], xy[0] + root.width, xy[1] + root.height)
                return BackdropFrame(preview, bounds, preview.width.toFloat() / root.width)
                    .also { cachedFrame = it }
            }
        }
        if (user < 0 || user != LockWallpaperTracker.sourceUser) return null
        val bitmap = LockWallpaperTracker.source ?: return null
        val placement = LockWallpaperTracker.placement ?: return null
        val zoom = LockWallpaperTracker.scale
        if (bitmap.isRecycled || placement.isEmpty || !zoom.isFinite() || zoom !in 1f..2f ||
            ActivityManager::class.java.callStatic("getCurrentUser") != user ||
            user != LockWallpaperTracker.sourceUser || bitmap !== LockWallpaperTracker.source) return null
        val cx = root.width / 2f
        val cy = root.height / 2f
        val mapped = Rect()
        RectF(cx + (placement.left - cx) * zoom, cy + (placement.top - cy) * zoom,
            cx + (placement.right - cx) * zoom, cy + (placement.bottom - cy) * zoom).roundOut(mapped)
        if (mapped.isEmpty) return null
        return BackdropFrame(bitmap, mapped, bitmap.width.toFloat() / mapped.width()).also { cachedFrame = it }
    }

    private var generation = -1
    fun onWallpaperChanged() {
        // Ignore the tracker's frequent zoom callbacks during unlock.
        if (generation == LockWallpaperTracker.generation) return
        generation = LockWallpaperTracker.generation
        refresh()
    }

    private val redraw = Runnable {
        Guard.run("$TAG.refresh", Unit) {
            cachedFrame = null
            lockFrameTime = -1L
            if (!active()) sharedLens = null
            else Guard.run("$TAG.release", Unit) { sharedLens?.clearTexture() }
            cards.keys.toList().forEach { if (it.isAttachedToWindow) it.invalidate() }
        }
    }

    fun refresh() {
        main.removeCallbacks(redraw)
        main.post(redraw)
    }
}
