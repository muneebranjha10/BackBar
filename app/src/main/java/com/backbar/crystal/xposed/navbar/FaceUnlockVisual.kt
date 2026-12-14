package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.navbar.face.NativeFaceAnimation
import com.backbar.crystal.xposed.systemui.LockWallpaperTracker
import com.backbar.crystal.xposed.systemui.WallpaperSurfaceSource
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import java.lang.ref.WeakReference

/**
 * Visual-only transition. Blur ONLY the active user's wallpaper bitmap,
 * not SystemUI, secure windows, notifications, or credential content.
 * No keypad, input handling, fake biometric approval or credential storage.
 */
internal class FaceUnlockVisual(root: View) : Drawable() {
    private val owner = WeakReference(root)
    private var animation: NativeFaceAnimation? = null
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val wallpaperRect = RectF()
    private val labelBounds = RectF()
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPath = Path()
    private val labelRadii = FloatArray(4)
    private var labelLens: BackdropV2Lens? = null
    private var labelFrame: BackdropFrame? = null
    private var labelGlassLogged = false
    private val labelFont = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private var blurNode: RenderNode? = null
    private var began = -1L
    var firstVisibleAt = -1L
        private set
    private var requestAt = Long.MIN_VALUE
    private var visualEpoch = 0
    private var blurW = 0
    private var blurH = 0
    private var face = false
    private var label: String? = null
    private var logged = false

    fun start(faceRunning: Boolean, credentialLabel: String?, swipeFrame: BackdropFrame?) {
        val v = owner.get() ?: return
        if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0) return
        began = SystemClock.uptimeMillis()
        firstVisibleAt = -1L
        requestAt = Long.MIN_VALUE
        visualEpoch++
        label = credentialLabel
        face = faceRunning
        logged = false
        labelGlassLogged = false
        if (face) animation = NativeFaceAnimation().also { it.begin() }
        setBounds(0, 0, v.width, v.height)
        Guard.run("FaceUnlockVisual.wallpaper", Unit) { prepareBlur(v, swipeFrame) }
        requestWallpaperIfNeeded()
        setVisible(true, false)
        invalidateSelf()
        v.postInvalidateOnAnimation()
    }

    fun activateFace() {
        if (began < 0L || face) return
        face = true
        animation = NativeFaceAnimation().also { it.begin() }
        invalidateSelf()
        owner.get()?.postInvalidateOnAnimation()
    }

    fun success(): Long = animation?.success() ?: 0L
    fun fail() { animation?.fail() }

    private fun currentUser(v: View): Int? {
        val user = v.context.call("getUserId") as? Int ?: return null
        return user.takeIf { ActivityManager::class.java.callStatic("getCurrentUser") == it }
    }

    private fun prepareBlur(v: View, swipeFrame: BackdropFrame?) {
        val user = currentUser(v) ?: return
        if (swipeFrame != null && !swipeFrame.bitmap.isRecycled) {
            val xy = IntArray(2)
            v.getLocationOnScreen(xy)
            val r = swipeFrame.screenRect
            wallpaperRect.set(r.left-xy[0].toFloat(),r.top-xy[1].toFloat(),
                r.right-xy[0].toFloat(),r.bottom-xy[1].toFloat())
            recordBlur(v,swipeFrame.bitmap)
            return
        }
        val recent = WallpaperSurfaceSource.recentBitmap()
        if (recent != null) {
            wallpaperRect.set(0f,0f,v.width.toFloat(),v.height.toFloat())
            recordBlur(v,recent)
            return
        }
        if (LockWallpaperTracker.sourceUser != user) return
        val bitmap = LockWallpaperTracker.source ?: return
        val placement = LockWallpaperTracker.placement ?: return
        if (bitmap.isRecycled || placement.isEmpty) return
        val zoom = LockWallpaperTracker.scale
        val cx = v.width * .5f
        val cy = v.height * .5f
        wallpaperRect.set(cx + (placement.left-cx)*zoom,
            cy + (placement.top-cy)*zoom, cx + (placement.right-cx)*zoom,
            cy + (placement.bottom-cy)*zoom)
        recordBlur(v,bitmap)
    }

    fun requestWallpaperIfNeeded() {
        val v = owner.get() ?: return
        if (began < 0L || blurNode != null || !v.isAttachedToWindow) return
        val user = currentUser(v) ?: return
        WallpaperSurfaceSource.recentBitmap()?.let { cached ->
            Guard.run("FaceUnlockVisual.cachedWallpaper", Unit) {
                wallpaperRect.set(0f,0f,v.width.toFloat(),v.height.toFloat())
                recordBlur(v,cached)
            }
            if (blurNode != null) { invalidateSelf(); return }
        }
        val now = SystemClock.uptimeMillis()
        if (requestAt != Long.MIN_VALUE && now-requestAt < 64L) return
        requestAt = now
        val epoch = visualEpoch
        WallpaperSurfaceSource.request(64L) { bitmap ->
            if (epoch != visualEpoch || began < 0L || blurNode != null ||
                !v.isAttachedToWindow || currentUser(v) != user) {
                // Published wallpaper cache owns this frame.
                return@request
            }
            Guard.run("FaceUnlockVisual.liveWallpaper",Unit) {
                wallpaperRect.set(0f,0f,v.width.toFloat(),v.height.toFloat())
                recordBlur(v,bitmap)
            }
            invalidateSelf()
            v.postInvalidateOnAnimation()
        }
    }

    /** Record and blur the wallpaper at a small size, then scale the already
     * softened image to the screen. Avoid a full-resolution blur per frame. */
    private fun recordBlur(v: View, bitmap: android.graphics.Bitmap) {
        if (bitmap.isRecycled || v.width <= 0 || v.height <= 0 || wallpaperRect.isEmpty) return
        val scale = minOf(1f,360f/maxOf(v.width,v.height))
        blurW = (v.width*scale).toInt().coerceAtLeast(1)
        blurH = (v.height*scale).toInt().coerceAtLeast(1)
        val node = RenderNode("LiquidBarCredentialWallpaper")
        node.setPosition(0,0,blurW,blurH)
        val c = node.beginRecording()
        try {
            c.drawColor(Color.BLACK)
            c.scale(blurW.toFloat()/v.width,blurH.toFloat()/v.height)
            c.drawBitmap(bitmap,null,wallpaperRect,bitmapPaint)
        } finally { node.endRecording() }
        val blur = maxOf(1f,32f*v.resources.displayMetrics.density*scale)
        node.setRenderEffect(RenderEffect.createBlurEffect(blur,blur,Shader.TileMode.CLAMP))
        blurNode?.discardDisplayList()
        blurNode = node
        // Preserve the wallpaper-only texture in root-local coordinates.
        // Its true pixel mapping is shared with the glass capsule.
        val rect = Rect()
        wallpaperRect.round(rect)
        if (!rect.isEmpty) labelFrame = BackdropFrame(bitmap, rect,
            bitmap.width.toFloat()/rect.width())
        Log.i("LiquidBarFaceSwipe","Wallpaper blur ready")
    }

    fun stop() {
        began = -1L
        visualEpoch++
        animation?.reset()
        animation = null
        blurNode?.discardDisplayList()
        blurNode = null
        labelFrame = null
        Guard.run("FaceUnlockVisual.clearGlass", Unit) { labelLens?.clearTexture() }
        labelLens = null
        setVisible(false, false)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || began < 0L || !v.isAttachedToWindow) return
        val elapsed = SystemClock.uptimeMillis() - began
        if (elapsed >= ReferenceFaceMotion.TIMEOUT_MS) return
        val density = v.resources.displayMetrics.density
        val t = (elapsed / 100f).coerceIn(0f,1f)
        val alpha = t*t*(3f-2f*t)
        val node = blurNode
        if (node != null && canvas.isHardwareAccelerated) {
            node.alpha = alpha
            val save = canvas.save()
            try {
                canvas.scale(v.width.toFloat()/blurW,v.height.toFloat()/blurH)
                canvas.drawRenderNode(node)
            } finally { canvas.restoreToCount(save) }
        }
        // Fade to the dark wallpaper look in the screenshot.
        canvas.drawColor(Color.argb((185f*alpha).toInt(),0,0,0))
        val y = v.height * .46f
        if (face) {
            Guard.run("FaceUnlockVisual.sourceAnimation", Unit) {
                val cutout = v.rootWindowInsets?.displayCutout
                val topCutout = cutout?.boundingRectTop
                val cx = if (topCutout != null && !topCutout.isEmpty)
                    topCutout.exactCenterX() else v.width*.5f
                val cy = maxOf(49f*density,(topCutout?.bottom ?: 0)+26f*density)
                animation?.draw(canvas,cx,cy,40f*density)
            }
        }
        label?.let {
            // Visual-only iOS-inspired passcode capsule. Native credential
            // input still opens through the original Samsung transition.
            textPaint.textSize = 16f * v.resources.displayMetrics.scaledDensity
            textPaint.typeface = labelFont
            textPaint.alpha = (245f*alpha).toInt()
            val halfW = minOf(v.width*.44f,maxOf(74f*density,textPaint.measureText(it)*.5f+22f*density))
            val halfH = 22f*density
            labelBounds.set(v.width*.5f-halfW,y-halfH,v.width*.5f+halfW,y+halfH)
            val frame = labelFrame
            val w = labelBounds.width()
            val h = labelBounds.height()
            labelPath.rewind()
            labelPath.addRoundRect(0f,0f,w,h,halfH,halfH,Path.Direction.CW)
            labelRadii.fill(halfH)
            val save = canvas.save()
            var glass = false
            try {
                canvas.translate(labelBounds.left,labelBounds.top)
                if (frame != null && !frame.bitmap.isRecycled) {
                    glass = Guard.run("FaceUnlockVisual.credentialGlass",false) {
                        val lens = labelLens ?: BackdropV2Lens().also { labelLens = it }
                        lens.draw(canvas,labelPath,frame,labelBounds.left,labelBounds.top,
                            w,h,labelRadii,halfH*.86f,18f*density,
                            fast = (v.display?.refreshRate ?: 60f)>90f,
                            opacity = alpha,credentialCapsule = true)
                    }
                }
            } finally { canvas.restoreToCount(save) }
            if (!glass) {
                // Honest optical-style fallback when wallpaper capture is
                // unavailable. Do not draw the previous opaque gray fill.
                labelPaint.style = Paint.Style.FILL
                labelPaint.shader = LinearGradient(labelBounds.left,labelBounds.top,
                    labelBounds.right,labelBounds.bottom,
                    intArrayOf(0x33FFFFFF,0x0CFFFFFF,0x28B5D9FF),
                    floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
                labelPaint.alpha = (255f*alpha).toInt()
                canvas.drawRoundRect(labelBounds,halfH,halfH,labelPaint)
                labelPaint.style = Paint.Style.STROKE
                labelPaint.strokeWidth = .85f*density
                labelPaint.shader = LinearGradient(labelBounds.left,labelBounds.top,
                    labelBounds.right,labelBounds.bottom,
                    intArrayOf(0xA0FFFFFF.toInt(),0x22FFFFFF,0x80CBE7FF.toInt()),
                    floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
                canvas.drawRoundRect(labelBounds,halfH,halfH,labelPaint)
                labelPaint.shader = null
            }
            if (glass && !labelGlassLogged) {
                labelGlassLogged = true
                Log.i("LiquidBarFaceSwipe","Credential capsule wallpaper refraction active")
            }
            canvas.drawText(it,v.width*.5f,y-(textPaint.ascent()+textPaint.descent())*.5f,textPaint)
        }
        if (alpha >= .6f && firstVisibleAt < 0L) firstVisibleAt = SystemClock.uptimeMillis()
        if (!logged && alpha > 0f) {
            logged = true
            Log.i("LiquidBarFaceSwipe","SOURCE_ANIMATION_DRAWN face=$face blur=${node != null} label=$label")
        }
        v.postInvalidateOnAnimation()
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
