package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.RoundedCorner
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.systemui.WallpaperSurfaceSource
import android.util.Log
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.systemui.LockWallpaperTracker
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * GlassLayer direct AGSL renderer applied to the moving sheet's rounded
 * bottom edge. Sample only the active user's static lock wallpaper, never
 * a screenshot of secure keyguard or notification content. Live wallpaper
 * or denied wallpaper access falls back to a translucent edge.
 */
internal class SwipeGlassSheet(root: View) : Drawable() {
    private val owner = WeakReference(root)
    private val main = Handler(Looper.getMainLooper())
    private val path = Path()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val radii = FloatArray(4)
    private val pathRadii = FloatArray(8)
    private val location = IntArray(2)
    private var sheetLens: BackdropV2Lens? = null
    private var pillLens: BackdropV2Lens? = null
    private var liveFrame: BackdropFrame? = null
    private var liveEpoch = 0
    private var liveSeenThisGesture = false
    private val outside = Path()
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val geometryRect = RectF()
    private var bodyLogged = false
    private var lastRenderStatus = ""
    private var frame: BackdropFrame? = null
    private var loading = false
    private var trackedGeneration = -1
    private var trackedScale = -1f
    private var wallpaperUser = -1
    private val pillPath = Path()
    private val pillRadii = FloatArray(4)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var attempted = false
    private var generation = 0
    private var travel = 0f
    private var bottom = 0f
    private var width = 0
    private var height = 0
    private var logged = false

    fun prepare() {
        val v = owner.get() ?: return
        if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0) return
        // Same-user check mirrors GlassLayer's lockscreen wallpaper loader.
        val user = v.context.call("getUserId") as? Int ?: return
        val current = ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return
        if (user != current) { clearWallpaper(); return }
        if (wallpaperUser != user) { clearWallpaper(); wallpaperUser = user }
        // Reuse GlassLayer's actual wallpaper engine bitmap and placement;
        // never sample credentials, notifications, or a secure screen capture.
        val tracked = LockWallpaperTracker.source
        val placement = LockWallpaperTracker.placement
        val gen = LockWallpaperTracker.generation
        val zoom = LockWallpaperTracker.scale
        if (LockWallpaperTracker.sourceUser == user && tracked != null &&
            !tracked.isRecycled && placement != null && !placement.isEmpty) {
            if (trackedGeneration != gen || trackedScale != zoom || frame == null) {
                val cx = v.width / 2f
                val cy = v.height / 2f
                val left = cx + (placement.left - cx) * zoom
                val top = cy + (placement.top - cy) * zoom
                val right = cx + (placement.right - cx) * zoom
                val bottom = cy + (placement.bottom - cy) * zoom
                val mapped = Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())
                if (!mapped.isEmpty) {
                    generation++
                    loading = false
                    frame = BackdropFrame(tracked, mapped, tracked.width.toFloat() / mapped.width())
                    trackedGeneration = gen
                    trackedScale = zoom
                    attempted = true
                    logged = false
                    HookEnv.log("SwipeGlassSheet: original GlassLayer wallpaper tracker attached")
                    invalidateSelf()
                }
            }
            return
        }
        if (attempted || loading) return
        attempted = true
        loading = true
        val token = ++generation
        val context = v.context
        val w = v.width
        val h = v.height
        v.getLocationOnScreen(location)
        val x = location[0]
        val y = location[1]
        worker.execute {
            val result = runCatching {
                val manager = WallpaperManager.getInstance(context)
                val which = if (manager.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0)
                    WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
                if (manager.getWallpaperInfo(which) != null) return@runCatching null
                val bitmap = manager.getWallpaperFile(which)?.use { file ->
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) return@use null
                    opts.inSampleSize = 1
                    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1600)
                        opts.inSampleSize *= 2
                    opts.inJustDecodeBounds = false
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                    BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, opts)
                } ?: return@runCatching null
                val scale = maxOf(w.toFloat() / bitmap.width, h.toFloat() / bitmap.height)
                val mappedWidth = (bitmap.width * scale).roundToInt()
                val mappedHeight = (bitmap.height * scale).roundToInt()
                val left = x + (w - mappedWidth) / 2
                val top = y + (h - mappedHeight) / 2
                BackdropFrame(bitmap, Rect(left, top, left + mappedWidth, top + mappedHeight), 1f / scale)
            }.getOrNull()
            main.post {
                if (token != generation) return@post
                loading = false
                // Do not retain a wallpaper across a user switch.
                if (ActivityManager::class.java.callStatic("getCurrentUser") != user) return@post
                frame = result
                HookEnv.log("SwipeGlassSheet: wallpaper refraction source=" + (result != null))
                invalidateSelf()
            }
        }
    }

    fun move(offset: Float, pillBottom: Float, w: Int, h: Int) {
        val v = owner.get() ?: return
        val density = v.resources.displayMetrics.density
        val nextBottom = SwipeSheetGeometry.bottom(pillBottom, h.toFloat(), density)
        val changed = offset != travel || nextBottom != bottom || width != w || height != h
        travel = offset
        bottom = nextBottom
        width = w
        height = h
        if (bounds.width() != w || bounds.height() != h) setBounds(0, 0, w, h)
        val visible = offset > 1f * density && bottom > 0f && w > 0 && h > 0
        if (isVisible != visible) setVisible(visible, false)
        if (visible) {
            val epoch = liveEpoch
            WallpaperSurfaceSource.request { bitmap ->
                if (epoch != liveEpoch || !isVisible || travel <= 0f) {
                    bitmap.recycle()
                    return@request
                }
                val root = owner.get()
                if (root == null || !root.isAttachedToWindow || root.width != w || root.height != h) {
                    bitmap.recycle()
                    return@request
                }
                root.getLocationOnScreen(location)
                liveFrame = BackdropFrame(bitmap, Rect(location[0], location[1],
                    location[0] + w, location[1] + h), bitmap.width.toFloat() / w,
                    capturedAt = android.os.SystemClock.uptimeMillis())
                liveSeenThisGesture = true
                invalidateSelf()
                root.postInvalidateOnAnimation()
            }
        } else if (liveFrame != null || liveSeenThisGesture) {
            liveEpoch++
            liveFrame = null
            liveSeenThisGesture = false
        }
        if (changed) {
            invalidateSelf()
            v.postInvalidateOnAnimation()
        }
    }

    private fun buildShape(v: View): Float {
        val density = v.resources.displayMetrics.density
        val native = v.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius
            ?.takeIf { it > 0 }?.toFloat() ?: 0f
        val radius = SwipeSheetGeometry.radius(width.toFloat(), height.toFloat(), density, native)
        // Whole sheet retains its original height and moves above the window.
        // Translation (rather than shortening a rectangle) preserves the
        // physical corner curvature for the entire swipe.
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        radii.fill(radius)
        pathRadii.fill(radius)
        path.reset()
        path.addRoundRect(rect, pathRadii, Path.Direction.CW)
        return radius
    }

    /**
     * The reference's wallpaper stays aligned across the moving edge.
     * Render the slight exposed-background dim only; do not duplicate or
     * translate the wallpaper itself behind the native clock.
     */
    fun drawBody(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || travel <= 0f || width <= 0 || height <= 0 || bottom <= 0f) return
        val radius = buildShape(v)
        outside.reset()
        outside.fillType = Path.FillType.EVEN_ODD
        outside.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        geometryRect.set(0f, bottom - height, width.toFloat(), bottom)
        outside.addRoundRect(geometryRect, radius, radius, Path.Direction.CW)
        bodyPaint.style = Paint.Style.FILL
        bodyPaint.color = 0x24000000
        canvas.drawPath(outside, bodyPaint)
    }

    /**
     * Refract the real wallpaper at the MOVING screen coordinates.
     * The mask translates, while the backdrop remains stationary.
     */
    override fun draw(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || travel <= 0f || bottom <= 0f || width <= 0 || height <= 0) return
        val density = v.resources.displayMetrics.density
        val radius = buildShape(v)
        val shift = bottom - height
        val save = canvas.save()
        try {
            canvas.translate(0f, shift)
            // Use only an inward curved edge band: never cover the clock or
            // shortcut centers with a duplicate opaque wallpaper sheet.
            outside.reset()
            outside.fillType = Path.FillType.EVEN_ODD
            outside.addPath(path)
            val inset = minOf(14f * density, width / 4f)
            val innerRadius = maxOf(0f, radius - inset)
            geometryRect.set(inset, -inset, width - inset, height - inset)
            outside.addRoundRect(geometryRect, innerRadius, innerRadius, Path.Direction.CW)
            canvas.clipPath(outside)
            // No long side strips: retain only the bottom lens and its corners.
            canvas.clipRect(0f, maxOf(0f, height - radius - inset), width.toFloat(), height.toFloat())
            val f = currentFrame()
            var refracted = false
            if (f != null && !f.bitmap.isRecycled) {
                v.getLocationOnScreen(location)
                refracted = Guard.run("SwipeGlassSheet.shader", false) {
                    val lens = sheetLens ?: BackdropV2Lens().also { sheetLens = it }
                    lens.draw(canvas, path, f, location[0].toFloat(), location[1] + shift,
                        width.toFloat(), height.toFloat(), radii, 14f * density, 9f * density)
                }
            }
            if (!refracted) {
                // Deliberately modest cosmetic fallback; never report this
                // as real optical refraction.
                paint.style = Paint.Style.FILL
                paint.color = 0x18FFFFFF
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = .75f * density
                paint.color = 0x66FFFFFF
                canvas.drawPath(path, paint)
            }
            if (refracted) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = .65f * density
                paint.color = 0x66FFFFFF
                canvas.drawPath(path, paint)
            }
            val status = "v2Lens=$refracted texture=${if (f != null && f === liveFrame) "live-wallpaper" else if (f != null) "static-wallpaper" else "none"} hardware=${canvas.isHardwareAccelerated}"
            if (status != lastRenderStatus) {
                lastRenderStatus = status
                Log.i("LiquidBarSwipeGlass", status)
            }
        } finally { canvas.restoreToCount(save) }
    }

    /** Use the same real backdrop shader on the indicator, not a solid-white fill. */
    fun drawPill(canvas: Canvas, bounds: RectF): Boolean {
        val v = owner.get() ?: return false
        val f = currentFrame() ?: return false
        if (f.bitmap.isRecycled || bounds.isEmpty || !canvas.isHardwareAccelerated) return false
        val w = bounds.width()
        val h = bounds.height()
        val radius = h / 2f
        pillPath.reset()
        pillPath.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
        pillRadii.fill(radius)
        v.getLocationOnScreen(location)
        val saved = canvas.save()
        return try {
            canvas.translate(bounds.left, bounds.top)
            Guard.run("SwipeGlassSheet.pill", false) {
                val lens = pillLens ?: BackdropV2Lens().also { pillLens = it }
                lens.draw(canvas, pillPath, f, location[0] + bounds.left,
                    location[1] + bounds.top, w, h, pillRadii, minOf(h / 2f, 10f * v.resources.displayMetrics.density),
                    minOf(h * .30f, 4f * v.resources.displayMetrics.density))
            }.also { ok ->
                if (ok) {
                    pillPaint.style = Paint.Style.STROKE
                    pillPaint.strokeWidth = 1.25f
                    pillPaint.color = 0xB0FFFFFF.toInt()
                    canvas.drawPath(pillPath, pillPaint)
                }
            }
        } finally { canvas.restoreToCount(saved) }
    }

    private fun currentFrame(): BackdropFrame? {
        val live = liveFrame
        if (live != null && android.os.SystemClock.uptimeMillis() - live.capturedAt <= 180L) return live
        // Once the live source takes over, never jump back to an old static
        // image midway through a gesture. An unavailable frame uses the rim.
        return if (liveSeenThisGesture) null else frame
    }

    fun reset() {
        travel = 0f
        liveEpoch++
        liveFrame = null
        liveSeenThisGesture = false
        setVisible(false, false)
        invalidateSelf()
    }

    fun clearWallpaper() {
        if (!attempted && frame == null && !loading) return
        generation++
        liveEpoch++
        liveFrame = null
        liveSeenThisGesture = false
        loading = false
        attempted = false
        frame = null
        trackedGeneration = -1
        trackedScale = -1f
        sheetLens = null
        pillLens = null
        logged = false
        bodyLogged = false
        lastRenderStatus = ""
    }

    fun release() { reset(); clearWallpaper() }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
    }
}
