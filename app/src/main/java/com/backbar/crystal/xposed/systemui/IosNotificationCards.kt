package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.data.source.PrefKeys
import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.notifications.GlassNotificationCard
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draw the ControlCenter 2.61 material on the existing background only.
 * The native row owns content, redaction, clipping, gestures and actions.
 */
internal object IosNotificationCards {
    private const val TAG = "IosNotificationCards"
    private const val BG = "com.android.systemui.statusbar.notification.row.NotificationBackgroundView"
    private const val ROW = "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
    private val main = Handler(Looper.getMainLooper())
    private val cards = WeakHashMap<View, GlassNotificationCard?>()
    private val stackRows = WeakHashMap<View, StackBinding>()
    private var rowKind: Class<*>? = null
    private var backgroundKind: Class<*>? = null
    private var firstShell = true
    private val xy = IntArray(2)
    private var sharedLens: BackdropV2Lens? = null
    private var lensRetryAt = 0L
    private var firstMaterial = true
    private var firstLens = true
    private val glass = LockGlass()
    private val fallbackTint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    private fun active() = GlassConfig.enabled && !DozeTracker.isDozing &&
        (GlassConfig.iosNotificationCenter || GlassConfig.lockCardGlass)

    private fun onLockScreen(row: View, bg: View? = null): Boolean {
        val host = LockNotificationStack.stackOwner(row)?.parent ?: row.parent
        val state = (host.field("mStatusBarState") as? Number)?.toInt()
        if (state != null) return IosNotificationGeometry.locked(state,false)
        val flag = host.call("onKeyguard") as? Boolean ?: row.call("isOnKeyguard") as? Boolean
            ?: row.field("mOnKeyguard") as? Boolean ?: bg.field("mOnKeyguard") as? Boolean
        return flag ?: (LockNotificationStack.inKeyguardHost(row) ||
            row.context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true)
    }

    fun install(): Int {
        val type = HookEnv.findClass(BG) ?: return 0
        val rowType = HookEnv.findClass(ROW) ?: return 0
        val method = type.findMethod("onDraw") {
            it.declaringClass == type && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return 0
        method.intercept { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if (Looper.myLooper() != Looper.getMainLooper()) {
                return@intercept chain.proceed()
            }
            val row = if (active() || GlassConfig.headsUp) findRow(view, rowType) else null
            var banner = false
            var paintedBlur = false
            val layer = Guard.run("$TAG.tint", -1) {
                if (row == null) return@run -1
                if (canvas.isHardwareAccelerated && GlassConfig.enabled && GlassConfig.headsUp && !DozeTracker.isDozing &&
                    LiquidBanners.painting(row)) {
                    val bounds = (view.field("mBackground") as? Drawable)?.bounds ?: return@run -1
                    val saved = LiquidBanners.material(view, row, canvas, bounds)
                    banner = saved >= 0
                    return@run saved
                }
                if (!active() || !onLockScreen(row, view) || !view.isShown ||
                    !canvas.isHardwareAccelerated || view.display?.displayId != 0 ||
                    PinKeyMotion.coversClock() || row.isPressed || view.isPressed ||
                    stockTransient(row) || row.field("mShowNoBackground") == true) return@run -1
                LockNotificationStack.observe(row)
                // Retain the native callback and ripple. Fade only a known, visible
                // fill when a texture or a working blur region is ready.
                val stock = view.field("mBackground") as? Drawable ?: return@run -1
                if (view !== row.field("mBackgroundNormal") || !stock.isVisible ||
                    drawableAlpha(view, stock) == 0 || stackClip(view) == null ||
                    isGroup(row) || (!LockCardBlur.ready(view) && lockFrame(view) == null)) return@run -1
                canvas.saveLayerAlpha(0f,0f,view.width.toFloat(),view.height.toFloat(),64)
            }
            // Run the real callback exactly once: it assigns the bounds and
            // owns the native ripple, clipping, contents and interaction.
            val result = try { chain.proceed() } finally {
                if (layer >= 0) canvas.restoreToCount(layer)
            }
            Guard.run("$TAG.paint", Unit) {
                if (!cards.containsKey(view)) cards[view] = null
                if (banner) {
                    val bounds = (view.field("mBackground") as? Drawable)?.bounds
                    if (bounds != null) LiquidBanners.rim(view, canvas, bounds)
                } else if (row != null && active()) {
                    val folded = LockNotificationStack.materialAllowed(row) && safeRow(row)
                    draw(view, canvas, row, folded) { paintedBlur = true }
                }
            }
            if (!paintedBlur) LockCardBlur.drop(view)
            result
        } ?: return 0
        rowKind = rowType
        backgroundKind = type

        DozeTracker.addListener(::refresh)
        HookEnv.log("$TAG: native background hook installed")
        val changes = rowType.hookAllAfter("setOnKeyguard") { chain, _ ->
            val row = chain.thisObject
            (row.field("mBackgroundNormal") as? View)?.postInvalidateOnAnimation()
            (row.field("mBackgroundNormalEffect") as? View)?.postInvalidateOnAnimation()
        }
        return 1 + changes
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

    private enum class DrawMode { NATIVE, GLASS, COINCIDENT_INK }
    private class StackBinding(main: View?, effect: View?, val owner: StackMaterial.Layer,
                               val coincident: Boolean) {
        val main = WeakReference(main)
        val effect = WeakReference(effect)

        fun forView(view: View): DrawMode = when (owner) {
            StackMaterial.Layer.MAIN -> when {
                view === main.get() -> DrawMode.GLASS
                coincident && view === effect.get() -> DrawMode.COINCIDENT_INK
                else -> DrawMode.NATIVE
            }
            StackMaterial.Layer.EFFECT -> when {
                view === effect.get() -> DrawMode.GLASS
                coincident && view === main.get() -> DrawMode.COINCIDENT_INK
                else -> DrawMode.NATIVE
            }
            StackMaterial.Layer.NONE -> DrawMode.NATIVE
        }
    }

    private fun isGroup(row: View) = row.call("isChildInGroup") == true ||
        row.call("isGroupExpanded") == true || row.field("mShowNoBackground") == true

    private fun stockTransient(row: View) = row.call("isPinned") == true || headsUp(row) ||
        row.call("isHeadsUpAnimatingAway") == true || row.field("mExpandAnimationRunning") == true ||
        row.call("isGroupExpansionChanging") == true

    private fun safeRow(row: View): Boolean {
        if (!row.isAttachedToWindow || !row.isShown || row.alpha <= 0f ||
            row.field("mShowNoBackground") == true || stockTransient(row)) return false
        val owner = LockNotificationStack.stackOwner(row) ?: return false
        if (owner === row) return row.call("isChildInGroup") != true &&
            row.call("isGroupExpanded") != true
        // Only decorate a real visible child. Leave group headers, animation,
        // clipping, redaction and row interactions to Samsung.
        return owner.isShown && owner.alpha > 0f && !stockTransient(owner)
    }

    private fun drawableAlpha(v: View, stock: Drawable) =
        StackMaterial.alpha(stock.alpha, v.field("mDrawableAlpha") as? Int, 1f)

    private fun stackClip(v: View): StackMaterial.Clip? =
        (v.field("mBackground") as? Drawable)?.bounds?.let { stackClip(v, it) }

    private fun stackClip(v: View, bounds: Rect): StackMaterial.Clip? {
        val height = (v.field("mActualHeight") as? Number)?.toInt()?.takeIf { it > 0 } ?: -1
        val top = (v.field("mClipTopAmount") as? Number)?.toInt() ?: 0
        val bottom = (v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0
        return StackMaterial.clip(bounds.left, bounds.top, bounds.right, bounds.bottom, v.width,
            v.height, height, top, bottom)
    }

    private fun layerAlpha(v: View?): Int {
        if (v == null || !v.isAttachedToWindow || !v.isShown || v.display?.displayId != 0 ||
            v.field("mIsPinned") == true || v.field("mExpandAnimationRunning") == true) return 0
        val stock = v.field("mBackground") as? Drawable ?: return 0
        if (!stock.isVisible || stackClip(v, stock.bounds) == null) return 0
        return StackMaterial.alpha(stock.alpha, v.field("mDrawableAlpha") as? Int, v.alpha)
    }

    private fun overlap(main: View, effect: View): Boolean {
        if (main.parent !== effect.parent || main.left != effect.left || main.top != effect.top ||
            main.width != effect.width || main.height != effect.height ||
            main.translationX != effect.translationX || main.translationY != effect.translationY ||
            main.scaleX != effect.scaleX || main.scaleY != effect.scaleY) return false
        val one = (main.field("mBackground") as? Drawable)?.bounds ?: return false
        val two = (effect.field("mBackground") as? Drawable)?.bounds ?: return false
        // One UI can advance the two insets on successive frames. One
        // rounded pixel does not make this a separate opaque background.
        val tolerance = (2f * main.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        return abs(one.left - two.left) <= tolerance && abs(one.right - two.right) <= tolerance &&
            StackMaterial.sameClip(stackClip(main, one), stackClip(effect, two), tolerance)
    }

    private fun bindStack(row: View): StackBinding? {
        val type = backgroundKind ?: return null
        val old = stackRows[row]
        val main = (row.field("mBackgroundNormal") as? View)?.takeIf { type.isInstance(it) }
        val effect = (row.field("mBackgroundNormalEffect") as? View)?.takeIf {
            it !== main && type.isInstance(it)
        }
        if (main == null && effect == null) { clearStackRow(row); return null }
        val mainAlpha = layerAlpha(main)
        val effectAlpha = layerAlpha(effect)
        val same = old != null && old.main.get() === main && old.effect.get() === effect
        val owner = StackMaterial.owner(mainAlpha, effectAlpha,
            if (same && old != null) old.owner else StackMaterial.Layer.NONE)
        val coincident = main != null && effect != null && mainAlpha > 0 && effectAlpha > 0 &&
            overlap(main, effect)
        if (same && old != null && old.owner == owner && old.coincident == coincident) return old
        val next = StackBinding(main, effect, owner, coincident)
        stackRows[row] = next
        // Pre-draw changes both retained render nodes together. On the first
        // actual bounds or a view rebind, schedule only one further redraw.
        old?.main?.get()?.takeIf { it !== main && it !== effect }?.invalidate()
        old?.effect?.get()?.takeIf { it !== main && it !== effect }?.invalidate()
        main?.invalidate()
        effect?.invalidate()
        return next
    }

    private fun clearStackRow(row: View) {
        val old = stackRows.remove(row) ?: return
        old.main.get()?.invalidate()
        old.effect.get()?.invalidate()
    }

    fun prepareStack(group: ViewGroup) = Guard.run("$TAG.stack", Unit) {
        val rows = rowKind ?: return@run
        for (i in 0 until group.childCount) {
            val row = group.getChildAt(i)
            if (!rows.isInstance(row)) continue
            val visible = row.visibility == View.VISIBLE && row.alpha > 0f
            if (visible && safeRow(row)) bindStack(row) else clearStackRow(row)
            val children = row.field("mChildrenContainer") as? ViewGroup ?: continue
            if (children.parent !== row) continue
            val showChildren = visible && children.isShown && children.alpha > 0f
            for (j in 0 until children.childCount) {
                val child = children.getChildAt(j)
                if (!rows.isInstance(child)) continue
                if (showChildren && safeRow(child)) bindStack(child) else clearStackRow(child)
            }
        }
    }

    fun releaseStack(group: ViewGroup) {
        for (row in stackRows.keys.toList()) {
            val owner = LockNotificationStack.stackOwner(row)
            if (owner == null || owner.parent === group || !row.isAttachedToWindow) clearStackRow(row)
        }
    }

    private inline fun draw(v: View, c: Canvas, row: View, stacked: Boolean, blurred: () -> Unit) {
        if (!v.isAttachedToWindow || !v.isShown || v.display?.displayId != 0 ||
            v.alpha <= 0f || row.alpha <= 0f) return
        val locked = onLockScreen(row,v)
        if (!locked || !GlassConfig.lockCardGlass || PinKeyMotion.coversClock() ||
            !c.isHardwareAccelerated || !row.isShown || row.isPressed || v.isPressed ||
            row.field("mShowNoBackground") == true || stockTransient(row)) return
        // During entry the stock drawing callback supplies the current bounds.
        // Clip the same moving material to them instead of popping in at rest.
        // SemBlurInfo may supply the entire fill on Samsung. Only use the
        // measured normal layer when its drawable supplies no geometry.
        val stock = v.field("mBackground") as? Drawable
        val samsung = (v === row.field("mBackgroundNormal") ||
            (v.id > 0 && runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull() == "backgroundNormal"))
        if (!samsung && stock?.isVisible != true) return
        val rect = stock?.bounds?.takeIf { !it.isEmpty && it.bottom <= v.height && it.right <= v.width }
            ?: if (samsung) {
                val actual = (v.field("mActualHeight") as? Number)?.toInt()
                    ?: (row.field("mActualHeight") as? Number)?.toInt() ?: row.height
                if (actual <= 0 || v.width <= 0) return
                val width = IosNotificationGeometry.width(v.width,
                    (v.field("mActualWidth") as? Number)?.toInt(),
                    (v.field("mBgWidth") as? Number)?.toInt())
                val left = if (v.layoutDirection == View.LAYOUT_DIRECTION_RTL) v.width - width else 0
                Rect(left,0,left+width,minOf(v.height,actual))
            } else return
        val clip = stackClip(v, rect) ?: return
        val binding = if (stacked) stackRows[row] else null
        if (binding?.coincident == true && binding.forView(v) == DrawMode.COINCIDENT_INK) return
        if (binding?.coincident != true && v === row.field("mBackgroundNormalEffect")) {
            val main = row.field("mBackgroundNormal") as? View
            if (main != null && main !== v && main.isShown && main.alpha >= .99f &&
                main.width == v.width && main.height == v.height &&
                (main.field("mDrawableAlpha") as? Number)?.toInt() != 0 &&
                (main.field("mBackground") as? Drawable)?.bounds?.isEmpty == false) return
        }


        val hostAlpha = (v.field("mDrawableAlpha") as? Number)?.toInt()
        val alpha = IosNotificationGeometry.ink(hostAlpha, stock?.alpha, samsung)
        if (alpha == 0 || stock.field("mIsPressed") == true || v.field("mIsPinned") == true ||
            v.field("mExpandAnimationRunning") == true || (!stacked && isGroup(row))) return
        val hasTexture = lockFrame(v) != null
        val d = v.resources.displayMetrics.density
        val normal = IosNotificationGeometry.radius(rect.width().toFloat(), rect.height().toFloat(), d)
        val radius = if (stacked || samsung) StackContinuity.radius(rect.width(), rect.height(),
            v.field("mCornerRadii") as? FloatArray, minOf(40f * d, rect.height() * .5f)) else normal
        if (radius <= 0f) return
        val card = cards[v] ?: GlassNotificationCard().also { cards[v] = it }
        card.geometry(rect.left.toFloat(), rect.top.toFloat(), rect.width().toFloat(),
            rect.height().toFloat(), radius, d)
        val save = c.save()
        try {
            // Reuse the OEM's visible portion rather than dropping the
            // whole material when a card is clipped by even one pixel.
            if (!c.clipRect(rect.left, clip.top, rect.right, clip.bottom)) return
            c.translate(card.bounds.left, card.bounds.top)
            c.clipPath(card.path)
            val radiusPx = GlassConfig.surface(PrefKeys.LOCKSCREEN_NOTIFICATIONS).blurRadiusPx
            val systemBlur = LockCardBlur.paint(v,c,rect.width(),rect.height(),radius,
                radiusPx.roundToInt().coerceIn(0,(36f*d).roundToInt()),alpha)
            if (systemBlur) blurred()
            if (stacked) {
                com.backbar.crystal.xposed.report.HookReporter.stackSurfaceDrawn()
                if (firstShell) {
                    firstShell = false
                    HookEnv.log("$TAG: continuous stack glass shell rendered")
                }
            }
            if (!hasTexture) {
                // Preserve the native fill under a light rim even on battery saver.
                card.crystal(c, if (systemBlur) alpha else alpha / 2, LockNotificationStack.tilt(row))
                return
            }
            val refracted = drawOptics(c, v, card, locked, stacked,
                if (systemBlur) (alpha * .74f).roundToInt() else alpha, d)
            if (firstMaterial) {
                firstMaterial = false
                HookEnv.log("$TAG: native background glass rendered")
            }
            // Finish above the wallpaper on both live and fallback paths.
            if (stacked) card.crystal(c, if (refracted) alpha / 3 else alpha, LockNotificationStack.tilt(row))
            else card.reflect(c, alpha, 0f, locked)
        } finally {
            c.restoreToCount(save)
        }
    }

    private fun drawOptics(c: Canvas, v: View, card: GlassNotificationCard, locked: Boolean,
                           stacked: Boolean, alpha: Int, d: Float): Boolean {
        try {
            val frame = if (locked) lockFrame(v) else AppShadeCover.visibleWallpaperFrame(v)
            if (frame == null) {
                if (locked) colorFor(v)?.let { color ->
                    fallbackTint.color = color
                    fallbackTint.alpha = alpha * (if (stacked) 12 else 23) / 100
                    c.drawPath(card.path, fallbackTint)
                }
                return false
            }
            val b = card.bounds
            v.getLocationOnScreen(xy)
            val x = xy[0] + b.left
            val y = xy[1] + b.top
            val screen = frame.screenRect
            val save = c.save()
            try {
                if (!c.clipRect(screen.left - x, screen.top - y, screen.right - x, screen.bottom - y))
                    return false
                if (locked) {
                    glass.transmit(c, card.path, frame, x, y, b.width(), b.height(),
                        (if (stacked) StackMaterial.TRANSMISSION else .93f - .36f * GlassConfig.lockCardTint) * alpha / 255f,
                        cardRadii = card.radii)
                    if (glass.lensDrawn) {
                        if (firstLens) {
                            firstLens = false
                            HookEnv.log("$TAG: wallpaper refraction rendered")
                        }
                        return true
                    }
                }
            } finally {
                c.restoreToCount(save)
            }
            if (!c.isHardwareAccelerated || android.os.SystemClock.uptimeMillis() < lensRetryAt) return false
            val lens = sharedLens ?: BackdropV2Lens().also { sharedLens = it }
            // The shader masks the bevel itself. No per-row layer, path clip or second row draw.
            val drawn = lens.draw(c, card.path, frame, x, y, b.width(), b.height(), card.radii,
                minOf((if (stacked) 18f else if (locked) 14f else 8f) * d, b.height() * (if (stacked) .29f else .23f)),
                (if (stacked) 10f else if (locked) 7.5f else 4f) * d, continuousEdge = true, fast = true,
                opacity = (if (stacked) StackMaterial.EDGE_OPACITY else .82f) * alpha / 255f,
                dispersionOverride = .32f, clearCover = true)
            if (drawn && firstLens) {
                firstLens = false
                HookEnv.log("$TAG: wallpaper refraction rendered")
            }
        } catch (failure: Throwable) {
            // A transient GPU/context failure must not disable later lock sessions.
            lensRetryAt = android.os.SystemClock.uptimeMillis() + 5000L
            sharedLens = null
            Guard.fail("$TAG.optics", failure)
        }
        return false
    }

    // Prefer the live texture. Static wallpaper decoding is deferred to
    // a worker. Never sample the shade or the secure window.
    private var lockFrameTime = -1L
    private var cachedUser = -1
    private var cachedRoot = WeakReference<View>(null)
    private var cachedFrame: BackdropFrame? = null
    private var cachedTint: Int? = null
    private var liveBitmap = WeakReference<android.graphics.Bitmap>(null)
    fun live(frame: BackdropFrame) = liveBitmap.get() === frame.bitmap
    private var samplePending = false
    private var sampleEpoch = 0L
    private var lastDemand = -1L
    private var nextSample = 0L
    private var sampleRoot = WeakReference<View>(null)
    private var sampleUser = -1
    private var continuous = false

    fun colorFor(view: View): Int? =
        if (cachedRoot.get() === view.rootView && lockFrameTime == view.drawingTime &&
            cachedUser == view.context.call("getUserId") && !DozeTracker.isDozing) cachedTint else null

    private fun stopSampling() {
        cancelSample()
        sampleRoot.clear()
        sampleUser = -1
        sampleEpoch++
        nextSample = 0L
        lastDemand = -1L
    }

    fun forgetWallpaper() {
        cachedFrame = null
        cachedRoot.clear()
        lockFrameTime = -1L
        cachedTint = null
        liveBitmap.clear()
        stopSampling()
    }

    fun lockFrame(v: View): BackdropFrame? {
        LockGlassAsset.watch(v.context)
        val root = v.rootView
        if (root.width <= 0 || root.height <= root.width || DozeTracker.isDozing ||
            !GlassConfig.enabled || !root.isAttachedToWindow || !root.isShown ||
            root.display?.displayId != 0 || root.display?.state != android.view.Display.STATE_ON) return null
        val user = v.context.call("getUserId") as? Int ?: android.os.Process.myUserHandle().call("getIdentifier") as? Int ?: return null
        if (user < 0) return null
        val time = v.drawingTime
        if (time > 0 && lockFrameTime == time && cachedUser == user && cachedRoot.get() === root)
            return cachedFrame
        if (ActivityManager::class.java.callStatic("getCurrentUser") != user) return null
        lockFrameTime = time
        cachedUser = user
        if (cachedRoot.get() !== root) cachedRoot = WeakReference(root)
        cachedFrame = null
        cachedTint = null
        val remote = LockGlassAsset.remotePackage(user) != null
        val moving = remote || WallpaperSurfaceSource.animatedLock()
        val tracked = if (moving) trackedFrame(root,user) else null
        val recent = if (remote) {
            SamsungLockWallpaper.latest(user)?.let {
                root.getLocationOnScreen(xy)
                BackdropFrame.cover(it,xy[0],xy[1],root.width,root.height,android.os.SystemClock.uptimeMillis())
            }
        } else if (moving) recentFrame(root) else null
        val frame = LockGlassAsset.resolve(root,user,tracked,recent,moving)
        if (moving && LiveGlassPolicy.refresh(LockGlassAsset.picked(user),moving,frame == null,v.isShown)) {
            demand(root,user,moving)
        } else if (samplePending) stopSampling()
        // Never keep a stale video frame when its source has gone away.
        cachedFrame = frame
        if (moving && recent != null && frame === recent) liveBitmap = WeakReference(recent.bitmap)
        else liveBitmap.clear()
        if (cachedFrame == null) cachedTint = LockGlassAsset.lockColor(root)
        return cachedFrame
    }

    // Only actual draws create demand. Multiple keys and rows share a single
    // request. Stop even on an attached root if drawing has ceased.
    private fun demand(root: View, user: Int, moving: Boolean) {
        if (sampleRoot.get() !== root || user != sampleUser) {
            stopSampling()
            sampleRoot = WeakReference(root)
            sampleUser = user
        }
        continuous = moving
        lastDemand = android.os.SystemClock.uptimeMillis()
        if (!samplePending) scheduleSample(maxOf(nextSample,lastDemand))
    }

    private fun cancelSample() {
        main.removeCallbacks(sample)
        samplePending = false
    }

    private fun scheduleSample(at: Long) {
        samplePending = true
        main.postAtTime(sample,at)
    }

    private fun validSample(root: View, user: Int) =
        LiveGlassPolicy.active(root.display?.state == android.view.Display.STATE_ON,
            DozeTracker.isDozing,LockGlassAsset.allowed(),
            root.display?.displayId == 0 && root.isAttachedToWindow && root.isShown &&
                root.windowVisibility == View.VISIBLE && !LockGlassAsset.picked(user),
            android.os.SystemClock.uptimeMillis() - lastDemand, user,
            ActivityManager::class.java.callStatic("getCurrentUser") as? Int)

    private val sample = Runnable {
        samplePending = false
        Guard.run("$TAG.wallpaper",Unit) {
            val root = sampleRoot.get() ?: return@run
            val user = sampleUser
            if (!validSample(root,user)) { stopSampling(); return@run }
            val request = sampleEpoch
            val now = android.os.SystemClock.uptimeMillis()
            // If the source is missing, busy or denied, make a bounded retry
            // without having to spin the main thread or invalidate a window.
            nextSample = now + LiveGlassPolicy.RETRY
            scheduleSample(nextSample)
            val remote = LockGlassAsset.remotePackage(user) != null
            val ready: (android.graphics.Bitmap) -> Unit = ready@{
                if (sampleEpoch != request || !validSample(root,user)) return@ready
                cancelSample()
                nextSample = now + when {
                    remote -> LockFrost.PERIOD
                    continuous -> LiveGlassPolicy.PERIOD
                    else -> LiveGlassPolicy.RETRY
                }
                wallpaperReady()
            }
            if (remote) SamsungLockWallpaper.request(root.context,user,ready)
            else WallpaperSurfaceSource.request(LiveGlassPolicy.PERIOD - 12L,onFrame = ready)
        }
    }

    fun wallpaperReady() {
        lockFrameTime = -1L
        cachedFrame = null
        cachedTint = null
        if (DozeTracker.isDozing || !GlassConfig.enabled) return
        Guard.run("$TAG.frame", Unit) {
            PinKeyMotion.onLiveTexture()
            com.backbar.crystal.xposed.navbar.LockscreenHomeIndicator.textureChanged()
            if (active() && !PinKeyMotion.coversClock()) {
                val kind = rowKind ?: return@run
                for (v in cards.keys.toList()) {
                    if (v.isAttachedToWindow && v.isShown && v.alpha > 0f &&
                        v.windowVisibility == View.VISIBLE && v.display?.displayId == 0 &&
                        findRow(v,kind)?.let { onLockScreen(it,v) } == true)
                        v.postInvalidateOnAnimation()
                }
            }
        }
    }

    // Some Samsung wallpaper engines supply an overscanned surface rather
    // than a bitmap at the exact display aspect ratio.
    private fun recentFrame(root: View, idleLens: Boolean = false): BackdropFrame? {
        val bitmap = WallpaperSurfaceSource.recentBitmap(idleLens = idleLens) ?: return null
        root.getLocationOnScreen(xy)
        return BackdropFrame.cover(bitmap,xy[0],xy[1],root.width,root.height,
            android.os.SystemClock.uptimeMillis())
    }

    internal fun trackedFrame(root: View, user: Int): BackdropFrame? {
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
        root.getLocationOnScreen(xy)
        if (!mapped.contains(0,0,root.width,root.height)) {
            // Some static engines report the unscaled crop, leaving the
            // bottom row and navigation pill outside the texture bounds.
            return BackdropFrame.cover(bitmap,xy[0],xy[1],root.width,root.height,0L)
        }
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
            if (DozeTracker.isDozing || !GlassConfig.enabled || (!active() && !GlassConfig.pinKeyMotion && !ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR,false))) {
                stopSampling()
                SamsungLockWallpaper.clear()
                liveBitmap.clear()
            }
            LockCardBlur.reset()
            glass.release()
            cachedFrame = null
            cachedRoot.clear()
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
