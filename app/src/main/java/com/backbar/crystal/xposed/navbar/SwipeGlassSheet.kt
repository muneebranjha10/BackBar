package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import android.app.WallpaperManager
import com.backbar.crystal.xposed.hook.openHostWallpaper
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
import com.backbar.crystal.xposed.glass.CanvasLens
import com.backbar.crystal.xposed.glass.GlassFallback
import com.backbar.crystal.xposed.systemui.WallpaperSurfaceSource
import android.util.Log
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.systemui.LockWallpaperTracker
import com.backbar.crystal.xposed.systemui.LockGlassAsset
import com.backbar.crystal.xposed.systemui.WallpaperPolicy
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
    var onPillTextureChanged: (() -> Unit)? = null
    private val owner = WeakReference(root)
    private val main = Handler(Looper.getMainLooper())
    private val path = Path()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val radii = FloatArray(4)
    private val location = IntArray(2)
    private var sheetLens: BackdropV2Lens? = null
    private val canvasLens = CanvasLens()
    private var shaderRetryAt = 0L
    private var retryIndex = 0
    private val retryWallpaper = Runnable {
        val v = owner.get()
        if (v != null && v.isAttachedToWindow && v.isShown && frame == null && !loading) {
            v.postInvalidateOnAnimation()
            onPillTextureChanged?.invoke()
        }
    }
    private var fileRetryAt = 0L
    private var pillLens: BackdropV2Lens? = null
    private var liveFrame: BackdropFrame? = null
    private var liveEpoch = 0
    private var liveSeenThisGesture = false
    private val outside = Path()
    private val bodyContour = Path()
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
    private var lastPrepareAt = Long.MIN_VALUE
    private var shapeWidth = -1
    private var shapeHeight = -1
    private var shapeRadius = -1f
    private var fallbackGradient: android.graphics.LinearGradient? = null
    private var fast = false
    private var lastRefreshCheck = 0L
    private var lastDrawNanos = 0L
    private var cadenceCount = 0
    private var cadenceSum = 0L
    private var cadenceSlow = 0
    private var prewarmAttempted = false
    private var lastStatusFrame = 0L
    private var lastLiveRequest = Long.MIN_VALUE

    fun prepare(force: Boolean = false) {
        val v = owner.get() ?: return
        if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0) return
        val now = android.os.SystemClock.uptimeMillis()
        if (!force && lastPrepareAt != Long.MIN_VALUE && now - lastPrepareAt < 100L) return
        lastPrepareAt = now
        LockGlassAsset.watch(v.context)
        // Same-user check mirrors GlassLayer's lockscreen wallpaper loader.
        val user = v.context.call("getUserId") as? Int
        val current = ActivityManager::class.java.callStatic("getCurrentUser") as? Int
        if (user == null || current == null || user != current) { clearWallpaper(); return }
        if (wallpaperUser != user) { clearWallpaper(); wallpaperUser = user }
        prewarm(v)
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
                v.getLocationOnScreen(location)
                val mapped = Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())
                mapped.offset(location[0], location[1])
                if (!mapped.isEmpty) {
                    generation++
                    loading = false
                    frame = BackdropFrame(tracked, mapped, tracked.width.toFloat() / mapped.width())
                    onPillTextureChanged?.invoke()
                    main.removeCallbacks(retryWallpaper)
                    retryIndex = 0
                    trackedGeneration = gen
                    trackedScale = zoom
                    attempted = true
                    HookEnv.log("SwipeGlassSheet: original GlassLayer wallpaper tracker attached")
                    invalidateSelf()
                }
            }
            return
        }
        // Invalidate stale engine ownership before loading a new local texture.
        if (trackedGeneration != -1) {
            frame = null
            trackedGeneration = -1
            attempted = false
        }
        if (frame?.bitmap?.isRecycled == true) { frame = null; attempted = false }
        if (loading || attempted && (frame != null || now < fileRetryAt)) return
        fileRetryAt = now + 2500L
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
                val bitmap = manager.openHostWallpaper(which)?.use { file ->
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
                if (token != generation) { result?.bitmap?.recycle(); return@post }
                loading = false
                // Do not retain a wallpaper across a user switch.
                if (ActivityManager::class.java.callStatic("getCurrentUser") != user) { result?.bitmap?.recycle(); return@post }
                main.removeCallbacks(retryWallpaper)
                frame = result
                if (result != null) retryIndex = 0
                onPillTextureChanged?.invoke()
                // The idle pill needs a wallpaper too, before any swipe starts.
                if (result == null && onPillTextureChanged != null) {
                    WallpaperPolicy.retryDelay(retryIndex)?.let { delay ->
                        retryIndex++
                        fileRetryAt = android.os.SystemClock.uptimeMillis() + delay
                        main.postDelayed(retryWallpaper, delay)
                    }
                    Guard.run("SwipeGlassSheet.idleWallpaper", Unit) {
                        WallpaperSurfaceSource.request(80L) { image ->
                            if (generation != token || image.isRecycled ||
                                ActivityManager::class.java.callStatic("getCurrentUser") != user ||
                                !v.isAttachedToWindow || v.width != w || v.height != h) return@request
                            // The idle pill rechecks the engine and user at draw time.
                            onPillTextureChanged?.invoke()
                        }
                    }
                }
                HookEnv.log("SwipeGlassSheet: wallpaper refraction source=" + (result != null))
                invalidateSelf()
            }
        }
    }

    fun move(offset: Float, pillBottom: Float, w: Int, h: Int) {
        val v = owner.get() ?: return
        val density = v.resources.displayMetrics.density
        val now = android.os.SystemClock.uptimeMillis()
        if (lastRefreshCheck == 0L || now - lastRefreshCheck >= 1000L) {
            lastRefreshCheck = now
            fast = (v.display?.refreshRate ?: 60f) > 90f
        }
        val nextBottom = SwipeSheetGeometry.bottom(pillBottom, h.toFloat(), density)
        val changed = offset != travel || nextBottom != bottom || width != w || height != h
        travel = offset
        bottom = nextBottom
        width = w
        height = h
        if (bounds.width() != w || bounds.height() != h) setBounds(0, 0, w, h)
        val visible = offset > 1f * density && bottom > 0f && w > 0 && h > 0
        if (isVisible != visible) setVisible(visible, false)
        if (visible && (lastLiveRequest == Long.MIN_VALUE || now - lastLiveRequest >= if (fast) 48L else 80L)) {
            lastLiveRequest = now
            val epoch = liveEpoch
            WallpaperSurfaceSource.request(if (fast) 48L else 80L) { bitmap ->
                if (epoch != liveEpoch || !isVisible || travel <= 0f) {
                    return@request
                }
                val root = owner.get()
                if (root == null || !root.isAttachedToWindow || root.width != w || root.height != h) {
                    return@request
                }
                root.getLocationOnScreen(location)
                liveFrame = BackdropFrame.cover(bitmap,location[0],location[1],w,h,
                    android.os.SystemClock.uptimeMillis()) ?: return@request
                liveSeenThisGesture = true
                invalidateSelf()
                root.postInvalidateOnAnimation()
            }
        } else if (!visible && (liveFrame != null || liveSeenThisGesture)) {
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
        if (shapeWidth != width || shapeHeight != height || shapeRadius != radius) {
            shapeWidth = width
            shapeHeight = height
            shapeRadius = radius
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            radii.fill(radius)
            SwipeCornerProfile.path(path, rect, radius)
            fallbackGradient = null
        }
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
        bodyContour.rewind()
        bodyContour.addPath(path, 0f, bottom - height)
        outside.addPath(bodyContour)
        bodyPaint.style = Paint.Style.FILL
        bodyPaint.color = 0x0C000000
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
            val f = currentFrame()
            val appearance = SwipeVisualPolicy.appearance(travel, density)
            val opacity = appearance * textureOpacity(f)
            v.getLocationOnScreen(location)
            val refracted = drawOpticalEdge(canvas, f, location[0].toFloat(),
                location[1] + shift, radius, density, appearance, opacity)
            // Drive opacity/geometry on display vsync while the swipe is visible,
            // not on the much slower wallpaper-copy cadence.
            v.postInvalidateOnAnimation()
            recordCadence()
            val now = android.os.SystemClock.uptimeMillis()
            if (lastStatusFrame == 0L || now - lastStatusFrame >= 250L) {
            lastStatusFrame = now
            val status = "fast=$fast v2Lens=$refracted texture=${if (f != null && f === liveFrame) "live-wallpaper" else if (f != null) "static-wallpaper" else "none"} hardware=${canvas.isHardwareAccelerated}"
            if (status != lastRenderStatus) {
                lastRenderStatus = status
                Log.i("LiquidBarSwipeGlass", status)
            }
            }
        } finally { canvas.restoreToCount(save) }
    }

    /**
     * Home's cover supplies its own unlocked launcher texture and already
     * translated canvas. No lock wallpaper loading, SystemUI state, gesture
     * handling or invalidation loop runs on this path.
     */
    fun drawCoverEdge(canvas: Canvas, backdrop: BackdropFrame?, shift: Float,
        w: Int, h: Int, appearance: Float): Boolean {
        val v=owner.get() ?: return false
        if(w<=0 || h<=0 || !shift.isFinite() || !appearance.isFinite() || appearance<=0f) return false
        width=w; height=h
        fast=(v.display?.refreshRate ?: 60f)>90f
        val radius=buildShape(v)
        val alpha=appearance.coerceIn(0f,1f)
        val save=canvas.save()
        return try {
            drawOpticalEdge(canvas,backdrop,0f,shift,radius,
                v.resources.displayMetrics.density,alpha,if(backdrop!=null) alpha else 0f,homeLens=true)
        } finally {canvas.restoreToCount(save)}
    }

    private fun drawOpticalEdge(canvas:Canvas, f:BackdropFrame?, sampleX:Float,
        sampleY:Float,radius:Float,density:Float,appearance:Float,opacity:Float,
        homeLens:Boolean=false):Boolean {
            // The shader owns the complete edge mask and feathers both its
            // depth and side ends. No second inset path or rectangular cut.
            if (!homeLens) canvas.clipRect(0f, maxOf(0f, height - radius - 76f * density),
                width.toFloat(), height.toFloat())
            var refracted = false
            if (f != null && !f.bitmap.isRecycled && opacity > 0f) {
                val now = android.os.SystemClock.uptimeMillis()
                if (canvas.isHardwareAccelerated && now >= shaderRetryAt) {
                    refracted = runCatching {
                        val lens = sheetLens ?: BackdropV2Lens().also { sheetLens = it }
                        lens.draw(canvas, path, f, sampleX, sampleY,
                            width.toFloat(), height.toFloat(), radii,
                            (if(homeLens) 18f else 34f)*density,(if(homeLens) 8f else 23f)*density,
                            continuousEdge = true, fast = fast, opacity = opacity,
                            dispersionOverride=if(homeLens) .18f else null,clearCover=homeLens)
                    }.getOrElse {
                        shaderRetryAt = now + 5000L
                        sheetLens = null
                        false
                    }
                }
                if (!refracted && !homeLens) {
                    refracted = runCatching {
                        canvasLens.edge(canvas,f,path,sampleX,sampleY,density,opacity)
                    }.getOrDefault(false)
                }
            }
            // A plain or protected wallpaper still needs a visible curved lip.
            // Confine the shadow and reflected strip to the inside of the sheet.
            if (!homeLens) {
                val save = canvas.save()
                try {
                    canvas.clipPath(path)
                    val strength = appearance * (if (refracted) .54f else 1f)
                    paint.style = Paint.Style.FILL
                    paint.shader = fallbackGradient ?: android.graphics.LinearGradient(0f,
                        height - minOf(height.toFloat(),42f*density),0f,height.toFloat(),
                        intArrayOf(0x000a1632,0x0d091329,0x42122234,0x1d89b3da,0x76e4f4ff,0xaaffffff.toInt()),
                        floatArrayOf(0f,.26f,.62f,.81f,.961f,1f),
                        android.graphics.Shader.TileMode.CLAMP).also { fallbackGradient = it }
                    paint.alpha = (255f*strength).toInt().coerceIn(0,255)
                    canvas.drawRect(0f,height-42f*density,width.toFloat(),height.toFloat(),paint)
                    paint.shader = null
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3.2f*density
                    paint.color = Color.WHITE
                    paint.alpha = (172f*strength).toInt().coerceIn(0,255)
                    canvas.drawPath(path,paint)
                } finally {
                    paint.shader = null
                    paint.alpha = 255
                    canvas.restoreToCount(save)
                }
            } else if (!refracted || opacity < 1f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = .65f * density
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = 0x36FFFFFF
                paint.shader = null
                paint.alpha = (54f * appearance *
                    (if (refracted) 1f - opacity else 1f)).toInt().coerceIn(0,255)
                canvas.drawPath(path, paint)
                paint.shader = null
                paint.alpha = 255
            }

        return refracted
    }

    /** Use the same real backdrop shader on the indicator, not a solid-white fill. */
    fun drawPill(canvas: Canvas, bounds: RectF): Boolean {
        val v = owner.get() ?: return false
        if (bounds.isEmpty || wallpaperUser < 0 ||
            ActivityManager::class.java.callStatic("getCurrentUser") != wallpaperUser) return false
        v.getLocationOnScreen(location)
        val f = currentFrame()?.takeIf { textureOpacity(it) > 0f }
            ?: WallpaperSurfaceSource.recentBitmap(idleLens = true)?.let {
                BackdropFrame.cover(it,location[0],location[1],v.width,v.height,
                    android.os.SystemClock.uptimeMillis())
            } ?: return false
        return drawOpticalPill(canvas,bounds,f,location[0]+bounds.left,
            location[1]+bounds.top,v.resources.displayMetrics.density,textureOpacity(f))
    }

    fun drawCoverPill(canvas:Canvas,bounds:RectF,backdrop:BackdropFrame?,sampleY:Float):Boolean {
        val v=owner.get() ?: return false
        val f=backdrop ?: return false
        if(f.bitmap.isRecycled || bounds.isEmpty || !canvas.isHardwareAccelerated) return false
        fast=(v.display?.refreshRate ?: 60f)>90f
        return drawOpticalPill(canvas,bounds,f,bounds.left,sampleY,
            v.resources.displayMetrics.density,1f)
    }

    private fun drawOpticalPill(canvas:Canvas,bounds:RectF,f:BackdropFrame,
        sampleX:Float,sampleY:Float,density:Float,opacity:Float):Boolean {
        val w = bounds.width()
        val h = bounds.height()
        val radius = h / 2f
        pillPath.reset()
        pillPath.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
        pillRadii.fill(radius)
        val saved = canvas.save()
        return try {
            canvas.translate(bounds.left, bounds.top)
            Guard.run("SwipeGlassSheet.pill", false) {
                if (!canvas.isHardwareAccelerated) return@run false
                val lens = pillLens ?: BackdropV2Lens().also { pillLens = it }
                lens.draw(canvas, pillPath, f, sampleX, sampleY, w, h, pillRadii,
                    minOf(h / 2f, 10f * density), minOf(h * .30f, 4f * density),
                    fast = fast, opacity = opacity)
            }.let { rendered ->
                rendered || Guard.run("SwipeGlassSheet.pillCanvas", false) {
                    canvasLens.edge(canvas,f,pillPath,sampleX,sampleY,minOf(density,h/16f),opacity)
                }
            }.also { ok ->
                if (ok) {
                    pillPaint.style = Paint.Style.STROKE
                    pillPaint.strokeWidth = 1.25f
                    pillPaint.color = 0x70FFFFFF
                    canvas.drawPath(pillPath, pillPaint)
                }
            }
        } finally { canvas.restoreToCount(saved) }
    }

    private fun prewarm(v: View) {
        if (prewarmAttempted || !v.isHardwareAccelerated) return
        prewarmAttempted = true
        // Construct both shader programs before a gesture reaches the edge.
        // On unsupported hardware the guarded renderer still fails gracefully.
        main.post {
            if (owner.get() !== v || !v.isAttachedToWindow) return@post
            Guard.run("SwipeGlassSheet.prewarm", Unit) {
                if (sheetLens == null) sheetLens = BackdropV2Lens()
                if (pillLens == null) pillLens = BackdropV2Lens()
            }
        }
    }

    /** Handoff only a recent, same-user wallpaper texture to the visual prelude. */
    fun transitionFrame(): BackdropFrame? {
        val v = owner.get() ?: return null
        val user = v.context.call("getUserId") as? Int ?: return null
        if (user != wallpaperUser || ActivityManager::class.java.callStatic("getCurrentUser") != user)
            return null
        val candidate = currentFrame() ?: return null
        return candidate.takeIf { !it.bitmap.isRecycled && textureOpacity(it) > 0f }
    }

    private fun currentFrame(): BackdropFrame? {
        val still = frame?.takeUnless { it.bitmap.isRecycled }
        val moving = liveFrame?.takeUnless { it.bitmap.isRecycled } ?: return still
        val age = android.os.SystemClock.uptimeMillis() - moving.capturedAt
        return if (GlassFallback.useLive(age,still != null)) moving else still
    }

    private fun textureOpacity(f: BackdropFrame?): Float {
        if (f == null) return 0f
        if (f !== liveFrame || frame?.bitmap?.isRecycled == false) return 1f
        val age = android.os.SystemClock.uptimeMillis() - f.capturedAt
        return SwipeVisualPolicy.textureOpacity(age)
    }

    // Draw cadence, not a GPU benchmark. Logs help diagnose missing frames
    // without allocating a trace object on every vsync.
    private fun recordCadence() {
        val now = System.nanoTime()
        val previous = lastDrawNanos
        lastDrawNanos = now
        if (previous == 0L) return
        val delta = now - previous
        if (delta <= 0L || delta > 100_000_000L) return
        cadenceCount++
        cadenceSum += delta
        if (delta > if (fast) 12_500_000L else 25_000_000L) cadenceSlow++
        if (cadenceCount >= 60) {
            Log.i("LiquidBarSwipeGlass", "draw cadence fps=" +
                (1_000_000_000.0 * cadenceCount / cadenceSum).roundToInt() +
                " slowIntervals=$cadenceSlow fast=$fast")
            cadenceCount = 0
            cadenceSum = 0
            cadenceSlow = 0
        }
    }

    fun reset() {
        if (travel == 0f && !isVisible && liveFrame == null && !liveSeenThisGesture) return
        travel = 0f
        lastDrawNanos = 0L
        lastLiveRequest = Long.MIN_VALUE
        liveEpoch++
        liveFrame = null
        liveSeenThisGesture = false
        setVisible(false, false)
        invalidateSelf()
    }

    fun clearWallpaper() {
        main.removeCallbacks(retryWallpaper)
        retryIndex = 0
        fileRetryAt = 0L
        lastPrepareAt = Long.MIN_VALUE
        canvasLens.clear()
        // Also invalidate an outstanding gesture capture before its first frame.
        liveEpoch++
        if (!attempted && frame == null && !loading && liveFrame == null) return
        generation++
        liveFrame = null
        liveSeenThisGesture = false
        loading = false
        attempted = false
        frame = null
        trackedGeneration = -1
        trackedScale = -1f
        Guard.run("SwipeGlassSheet.clearTexture", Unit) {
            sheetLens?.clearTexture()
            pillLens?.clearTexture()
        }
        lastRenderStatus = ""
    }

    fun release() {
        onPillTextureChanged = null
        reset(); clearWallpaper()
        Guard.run("SwipeGlassSheet.releaseOptics",Unit) { sheetLens?.clearTexture(); pillLens?.clearTexture() }
        sheetLens=null;pillLens=null
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
    }
}
