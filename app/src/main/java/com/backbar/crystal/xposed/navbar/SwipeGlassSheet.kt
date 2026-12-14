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
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.LiquidGlassRenderer
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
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
    private var renderer: LiquidGlassRenderer? = null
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
    private val style = LiquidGlassStyle(refraction = 2.15f, reflection = 1.35f, rim = 1.45f,
        shadow = 1f, edgeScale = 1f, rimWidthScale = 1.4f)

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
        val density = owner.get()?.resources?.displayMetrics?.density ?: return
        travel = offset
        bottom = (pillBottom + 10f * density).coerceIn(0f, h.toFloat())
        width = w
        height = h
        setBounds(0, 0, w, h)
        val visible = offset > 2f * density && bottom > 0f && w > 0 && h > 0
        if (isVisible != visible) setVisible(visible, false)
        if (visible) invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || travel <= 0f || bottom <= 0f || width <= 0) return
        val density = v.resources.displayMetrics.density
        val radius = minOf(38f * density, bottom / 2f, width / 2f)
        // Only the curved lower edge is drawn above the native lockscreen.
        // This leaves the real clock/shortcut contents unobscured.
        rect.set(0f, 0f, width.toFloat(), bottom)
        radii[0] = 0f; radii[1] = 0f; radii[2] = radius; radii[3] = radius
        for (i in 0..3) { pathRadii[i * 2] = radii[i]; pathRadii[i * 2 + 1] = radii[i] }
        path.reset()
        path.addRoundRect(rect, pathRadii, Path.Direction.CW)
        val save = canvas.save()
        try {
            canvas.clipRect(0f, maxOf(0f, bottom - 76f * density), width.toFloat(), bottom)
            val f = frame
            var refracted = false
            if (f != null) {
                v.getLocationOnScreen(location)
                refracted = Guard.run("SwipeGlassSheet.shader", false) {
                    val r = renderer ?: LiquidGlassRenderer().also { renderer = it }
                    r.drawDirect(canvas, path, f, f.bitmap, location[0].toFloat(), location[1].toFloat(),
                        width.toFloat(), bottom, radii, 0x0AFFFFFF, style, alpha = 1f)
                }
            }
            if (!refracted) {
                paint.style = Paint.Style.FILL
                paint.color = 0x12ffffff
                canvas.drawPath(path, paint)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density.coerceAtLeast(1f)
            paint.color = 0x70ffffff
            canvas.drawPath(path, paint)
            if (!logged) {
                logged = true
                HookEnv.log("SwipeGlassSheet: moving edge DRAWN; refraction=$refracted")
            }
        } finally { canvas.restoreToCount(save) }
    }

    /** Use the same real backdrop shader on the indicator, not a solid-white fill. */
    fun drawPill(canvas: Canvas, bounds: RectF): Boolean {
        val v = owner.get() ?: return false
        val f = frame ?: return false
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
                val r = renderer ?: LiquidGlassRenderer().also { renderer = it }
                r.drawDirect(canvas, pillPath, f, f.bitmap, location[0] + bounds.left,
                    location[1] + bounds.top, w, h, pillRadii, 0x30FFFFFF, style, alpha = 1f)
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

    fun reset() {
        travel = 0f
        setVisible(false, false)
        invalidateSelf()
    }

    fun clearWallpaper() {
        if (!attempted && frame == null && !loading) return
        generation++
        loading = false
        attempted = false
        frame = null
        trackedGeneration = -1
        trackedScale = -1f
        renderer?.release()
        renderer = null
        logged = false
    }

    fun release() { reset(); clearWallpaper() }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
    }
}
