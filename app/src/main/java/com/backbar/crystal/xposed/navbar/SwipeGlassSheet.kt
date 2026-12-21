package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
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
import com.backbar.crystal.xposed.systemui.LockGlassAsset
import com.backbar.crystal.xposed.systemui.IosNotificationCards
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import java.lang.ref.WeakReference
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
    private var pillLens: BackdropV2Lens? = null
    private var liveFrame: BackdropFrame? = null
    private var liveEpoch = 0
    private var liveSeenThisGesture = false
    private val outside = Path()
    private val bodyContour = Path()
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastRenderStatus = ""
    private var frame: BackdropFrame? = null
    private var wallpaperUser = -1
    private val pillPath = Path()
    private val pillRadii = FloatArray(4)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
        val remote = LockGlassAsset.samsungLive(user)
        val animated = remote || WallpaperSurfaceSource.animatedLock()
        val sample = if (remote) com.backbar.crystal.xposed.systemui.SamsungLockWallpaper.latest(user)
            else if (animated) WallpaperSurfaceSource.recentBitmap() else null
        val latest = sample?.let {
            v.getLocationOnScreen(location)
            BackdropFrame.cover(it,location[0],location[1],v.width,v.height,now)
        }
        val next = LockGlassAsset.resolve(v,user,IosNotificationCards.trackedFrame(v,user),latest,animated)
        if (next?.bitmap !== frame?.bitmap || next?.screenRect != frame?.screenRect) {
            frame = next
            onPillTextureChanged?.invoke()
            invalidateSelf()
        }
        if (!remote && next == null && onPillTextureChanged != null &&
            WallpaperSurfaceSource.recentBitmap(idleLens = true) == null) {
            val token = liveEpoch
            Guard.run("SwipeGlassSheet.idleWallpaper", Unit) {
                WallpaperSurfaceSource.request(80L) {
                    if (token == liveEpoch && owner.get() === v && v.isAttachedToWindow &&
                        wallpaperUser == user && ActivityManager::class.java.callStatic("getCurrentUser") == user) {
                        onPillTextureChanged?.invoke()
                        v.postInvalidateOnAnimation()
                    }
                }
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
        val visible = offset > density && bottom > 0f && w > 0 &&
            SwipeVisualPolicy.remaining(offset, h) > 0f
        if (isVisible != visible) setVisible(visible, false)
        if (visible && LockGlassAsset.samsungLive(wallpaperUser)) {
            IosNotificationCards.lockFrame(v)?.let { frame = it }
        } else if (visible && !LockGlassAsset.picked(wallpaperUser) &&
            (frame == null || WallpaperSurfaceSource.animatedLock()) && (lastLiveRequest == Long.MIN_VALUE || now - lastLiveRequest >= if (fast) 48L else 80L)) {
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
        bodyPaint.alpha = (12f * SwipeVisualPolicy.remaining(travel, height)).toInt()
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
            val appearance = SwipeVisualPolicy.appearance(travel, density) *
                SwipeVisualPolicy.remaining(travel, height)
            val opacity = appearance * textureOpacity(f)
            v.getLocationOnScreen(location)
            val refracted = drawOpticalEdge(canvas, f, location[0].toFloat(),
                location[1] + shift, radius, density, appearance, opacity)
            // MOVE and spring frames drive geometry. A stationary finger
            // over a static wallpaper must not keep redrawing the whole shade.
            if (f != null && f === liveFrame && frame == null) v.postInvalidateOnAnimation()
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
                            (if(homeLens) 18f else 43f)*density,(if(homeLens) 8f else 31f)*density,
                            continuousEdge = true, fast = fast, opacity = opacity,
                            dispersionOverride=if(homeLens) .18f else .62f,clearCover=homeLens)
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
                    val strength = appearance * (if (refracted) .68f else 1f)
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
    fun drawPill(canvas: Canvas, bounds: RectF, strength: Float = 1f): Boolean {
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
            location[1]+bounds.top,v.resources.displayMetrics.density,textureOpacity(f)*strength)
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
                    h * .5f, minOf(h * .62f, 8f * density),
                    fast = fast, opacity = opacity, dispersionOverride = .56f, pill = true,
                    liveBlur = com.backbar.crystal.xposed.prefs.ModulePrefs.float(
                        com.backbar.crystal.data.source.PrefKeys.NAV_BAR_STYLE,0f).toInt() == 2)
            }.let { rendered ->
                rendered || Guard.run("SwipeGlassSheet.pillCanvas", false) {
                    canvasLens.edge(canvas,f,pillPath,sampleX,sampleY,minOf(density,h/16f),opacity)
                }
            }.also { ok ->
                if (ok) {
                    pillPaint.style = Paint.Style.STROKE
                    pillPaint.strokeWidth = maxOf(1f, .56f*density)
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

    private fun currentFrame(): BackdropFrame? {
        val still = frame?.takeUnless { it.bitmap.isRecycled }
        val moving = liveFrame?.takeUnless { it.bitmap.isRecycled } ?: return still
        val age = android.os.SystemClock.uptimeMillis() - moving.capturedAt
        if (LockGlassAsset.picked(wallpaperUser)) return still
        if (WallpaperSurfaceSource.animatedLock() && age in 0L..1000L &&
            moving.capturedAt >= (still?.capturedAt ?: 0L)) return moving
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
        wallpaperUser = -1
        lastLiveRequest = Long.MIN_VALUE
        lastPrepareAt = Long.MIN_VALUE
        canvasLens.clear()
        // Also invalidate an outstanding gesture capture before its first frame.
        liveEpoch++
        liveFrame = null
        liveSeenThisGesture = false
        frame = null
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

}
