package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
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
import com.backbar.crystal.xposed.notifications.GlassNotificationCard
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
    private val cards = WeakHashMap<View, GlassNotificationCard?>()
    private val spring = Interpolator { NotificationSpring.progress(it) }
    private val xy = IntArray(2)
    private var sharedLens: BackdropV2Lens? = null
    private var lensFailed = false
    private var firstMaterial = true
    private var firstLens = true
    private val glass = LockGlass()

    private fun active() = GlassConfig.enabled && !DozeTracker.isDozing &&
        (GlassConfig.iosNotificationCenter || GlassConfig.stackNotifications)

    private fun onLockScreen(row: View) =
        row.field("mOnKeyguard") == true || row.parent.field("mStatusBarState") == 1 ||
            LockNotificationStack.inKeyguardHost(row)

    fun install(): Int {
        val type = HookEnv.findClass(BG) ?: return 0
        val rowType = HookEnv.findClass(ROW) ?: return 0
        val method = type.findMethod("onDraw") {
            it.declaringClass == type && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return 0
        method.intercept { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if (Looper.myLooper() != Looper.getMainLooper() || !canvas.isHardwareAccelerated) {
                return@intercept chain.proceed()
            }
            // Reduce only the stock background ink, even if a live wallpaper
            // has no texture. Never fade the parent, icons, text or controls.
            var banner = false
            val layer = Guard.run("$TAG.tint", -1) {
                if (GlassConfig.enabled && GlassConfig.headsUp && !DozeTracker.isDozing) {
                    val owner = findRow(view, rowType)
                    val bounds = (view.field("mBackground") as? Drawable)?.bounds
                    if (owner != null && bounds != null && LiquidBanners.painting(owner)) {
                        val saved = LiquidBanners.material(view, owner, canvas, bounds)
                        banner = saved >= 0
                        return@run saved
                    }
                }
                if (active() && GlassConfig.stackNotifications && view.width > 0 && view.height > 0 &&
                    !view.isPressed && view.isShown && view.display?.displayId == 0) {
                    val row = findRow(view, rowType)
                    if (row != null && !row.isPressed && onLockScreen(row) &&
                        !headsUp(row) && row.call("isPinned") != true &&
                        row.call("isHeadsUpAnimatingAway") != true && row.call("isChildInGroup") != true &&
                        row.call("isGroupExpanded") != true && row.field("mShowNoBackground") != true &&
                        row.field("mExpandAnimationRunning") != true && row.call("isGroupExpansionChanging") != true)
                        if (duplicateEffect(view, row)) {
                            // Run the OEM callback once for its state/bounds, but
                            // don't lay a second dark fill over the primary glass.
                            canvas.save().also { canvas.clipRect(0, 0, 0, 0) }
                        } else canvas.saveLayerAlpha(0f, 0f, view.width.toFloat(),
                            view.height.toFloat(), StackMaterial.STOCK_INK)
                    else -1
                } else -1
            }
            // Run exactly once to preserve drawable bounds and native animation.
            val result = try { chain.proceed() } finally {
                if (layer >= 0) canvas.restoreToCount(layer)
            }
            Guard.run("$TAG.paint", Unit) {
                // Remember stock rows too so enabling glass updates existing display lists.
                if (!cards.containsKey(view)) cards[view] = null
                if (banner) {
                    val bounds = (view.field("mBackground") as? Drawable)?.bounds
                    if (bounds != null) LiquidBanners.rim(view, canvas, bounds)
                } else if (active()) draw(view, canvas, rowType)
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
                !rowType.isInstance(row) || !GlassConfig.iosNotificationCenter ||
                (GlassConfig.stackNotifications && onLockScreen(row)) ||
                row.call("isPinned") == true || row.call("isHeadsUp") == true ||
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

    // Samsung exposes isHeadsUpState on ExpandableNotificationRow. Older
    // branches use a field or the AOSP accessor. Skip all transient banners.
    internal fun headsUp(row: View): Boolean =
        (row.call("isHeadsUpState") ?: row.field("mIsHeadsUp") ?: row.call("isHeadsUp")) == true

    private fun duplicateEffect(v: View, row: View): Boolean {
        if (v !== row.field("mBackgroundNormalEffect")) return false
        val main = row.field("mBackgroundNormal") as? View ?: return false
        return main !== v && main.parent === v.parent && main.isShown && main.alpha >= .99f &&
            main.width == v.width && main.height == v.height &&
            (main.field("mDrawableAlpha") as? Number)?.toInt() != 0 &&
            (main.field("mBackground") as? Drawable)?.bounds?.isEmpty == false
    }

    private fun draw(v: View, c: Canvas, rowType: Class<*>) {
        if (!v.isAttachedToWindow || !v.isShown || v.display?.displayId != 0 || v.alpha <= 0f) return
        val row = findRow(v, rowType) ?: return
        if (row.alpha <= 0f) return
        val locked = v.field("mOnKeyguard") == true || onLockScreen(row)
        if (!locked && !GlassConfig.iosNotificationCenter) return
        // Keep a single surface during normal arrivals. Only paint inside
        // the already checked native bounds, never on a heads-up banner.
        val stacked = locked && GlassConfig.stackNotifications
        if (!stacked && row.field("mDrawingAppearAnimation") == true) return
        if (locked) LockNotificationStack.observe(row)
        // Samsung sometimes composites two backgrounds for the same row.
        // Avoid doubling the tint and rim when the main layer already draws.
        if (locked && duplicateEffect(v, row)) return
        val stock = v.field("mBackground") as? Drawable ?: return
        val rect = stock.bounds
        if (!IosNotificationGeometry.visibleBounds(rect.left, rect.top, rect.right, rect.bottom,
                v.width, v.height, (v.field("mClipTopAmount") as? Number)?.toInt() ?: 0,
                (v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0)) return

        val alpha = ((v.field("mDrawableAlpha") as? Number)?.toInt()?.takeIf { it >= 0 }
            ?: stock.alpha).coerceIn(0, 255)
        val grouped = row.call("isChildInGroup") == true || row.call("isGroupExpanded") == true ||
            row.field("mShowNoBackground") == true
        val transient = v.isPressed || row.isPressed || stock.field("mIsPressed") == true ||
            row.call("isPinned") == true || v.field("mIsPinned") == true || headsUp(row) ||
            row.call("isHeadsUpAnimatingAway") == true || v.field("mExpandAnimationRunning") == true ||
            row.field("mExpandAnimationRunning") == true || row.call("isGroupExpansionChanging") == true
        if (!IosNotificationGeometry.eligible(alpha, locked, DozeTracker.isDozing, grouped, transient)) return

        val d = v.resources.displayMetrics.density
        val normal = IosNotificationGeometry.radius(rect.width().toFloat(), rect.height().toFloat(), d)
        val radius = if (stacked) StackContinuity.radius(rect.width(), rect.height(),
            v.field("mCornerRadii") as? FloatArray, minOf(40f * d, rect.height() * .5f)) else normal
        if (radius <= 0f) return
        val card = cards[v] ?: GlassNotificationCard().also { cards[v] = it }
        card.geometry(rect.left.toFloat(), rect.top.toFloat(), rect.width().toFloat(),
            rect.height().toFloat(), radius, d)
        val save = c.save()
        try {
            c.translate(card.bounds.left, card.bounds.top)
            if (!stacked) card.draw(c, alpha)
            if (stacked) c.clipPath(card.path)
            // While dragging, let the real live wallpaper transmit through
            // the card rather than replaying a spatially stale snapshot.
            if ((!stacked || !LockNotificationStack.inMotion(row)) && (locked || !lensFailed))
                drawOptics(c, v, card, locked, alpha, d)
            if (stacked) card.crystal(c, alpha, LockNotificationStack.tilt(row))
            if (firstMaterial) {
                firstMaterial = false
                HookEnv.log("$TAG: native background glass rendered")
            }
            if (!stacked) card.reflect(c, alpha, if (locked) LockNotificationStack.tilt(row) else 0f, locked)
        } finally {
            c.restoreToCount(save)
        }
    }

    private fun drawOptics(c: Canvas, v: View, card: GlassNotificationCard, locked: Boolean, alpha: Int, d: Float) {
        try {
            val frame = (if (locked) lockFrame(v) else AppShadeCover.visibleWallpaperFrame(v)) ?: return
            val b = card.bounds
            v.getLocationOnScreen(xy)
            val x = xy[0] + b.left
            val y = xy[1] + b.top
            if (x < frame.screenRect.left || y < frame.screenRect.top ||
                x + b.width() > frame.screenRect.right || y + b.height() > frame.screenRect.bottom) return
            if (locked) {
                val transmission = if (GlassConfig.stackNotifications) CrystalLight.CARD else .45f
                glass.transmit(c, card.path, frame, x, y, b.width(), b.height(), transmission * alpha / 255f)
            }
            if (lensFailed) return
            val lens = sharedLens ?: BackdropV2Lens().also { sharedLens = it }
            // The shader masks the bevel itself. No per-row layer, path clip or second row draw.
            val drawn = lens.draw(c, card.path, frame, x, y, b.width(), b.height(), card.radii,
                minOf((if (locked) 14f else 8f) * d, b.height() * .23f), (if (locked) 7.5f else 4f) * d, continuousEdge = true, fast = true,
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

    // Prefer the live texture. Static wallpaper decoding is deferred to
    // a worker. Never sample the shade or the secure window.
    private var lockFrameTime = -1L
    private var cachedUser = -1
    private var cachedFrame: BackdropFrame? = null
    fun lockFrame(v: View): BackdropFrame? {
        val root = v.rootView
        if (root.width <= 0 || root.height <= root.width) return null
        val user = v.context.call("getUserId") as? Int ?: return null
        val time = v.drawingTime
        if (time > 0 && lockFrameTime == time && cachedUser == user) return cachedFrame
        lockFrameTime = time
        cachedUser = user
        cachedFrame = null
        if (user < 0 || ActivityManager::class.java.callStatic("getCurrentUser") != user) return null
        val frame = trackedFrame(root, user) ?: recentFrame(root) ?: LockGlassAsset.frame(root, user) ?: return null
        cachedFrame = frame
        return frame
    }

    // A live Samsung engine can skip CanvasEngine entirely. Only borrow
    // an existing current-user lock wallpaper with the same screen crop.
    private fun recentFrame(root: View): BackdropFrame? {
        val bitmap = WallpaperSurfaceSource.recentBitmap() ?: return null
        if (bitmap.width.toLong() * root.height / root.width !in
            (bitmap.height - 2L)..(bitmap.height + 2L)) return null
        root.getLocationOnScreen(xy)
        val bounds = Rect(xy[0], xy[1], xy[0] + root.width, xy[1] + root.height)
        return BackdropFrame(bitmap, bounds, bitmap.width.toFloat() / root.width)
    }

    private fun trackedFrame(root: View, user: Int): BackdropFrame? {
        if (user != LockWallpaperTracker.sourceUser) return null
        val bitmap = LockWallpaperTracker.source ?: return null
        val placement = LockWallpaperTracker.placement ?: return null
        val zoom = LockWallpaperTracker.scale
        if (bitmap.isRecycled || placement.isEmpty || !zoom.isFinite() || zoom !in 1f..2f ||
            user != LockWallpaperTracker.sourceUser || bitmap !== LockWallpaperTracker.source) return null
        val cx = root.width / 2f
        val cy = root.height / 2f
        val mapped = Rect()
        RectF(cx + (placement.left - cx) * zoom, cy + (placement.top - cy) * zoom,
            cx + (placement.right - cx) * zoom, cy + (placement.bottom - cy) * zoom).roundOut(mapped)
        if (mapped.isEmpty) return null
        root.getLocationOnScreen(xy)
        mapped.offset(xy[0], xy[1])
        return BackdropFrame(bitmap, mapped, bitmap.width.toFloat() / mapped.width())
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
            LockNotificationStack.refresh()
            glass.release()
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
