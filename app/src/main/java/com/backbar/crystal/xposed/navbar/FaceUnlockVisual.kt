package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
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
    private var blurNode: RenderNode? = null
    private var began = -1L
    private var face = false
    private var label: String? = null
    private var logged = false

    fun start(faceRunning: Boolean, credentialLabel: String?) {
        val v = owner.get() ?: return
        if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0) return
        began = SystemClock.uptimeMillis()
        label = credentialLabel
        face = faceRunning
        logged = false
        if (face) animation = NativeFaceAnimation().also { it.begin() }
        setBounds(0, 0, v.width, v.height)
        Guard.run("FaceUnlockVisual.wallpaper", Unit) { prepareBlur(v) }
        setVisible(true, false)
        invalidateSelf()
        v.postInvalidateOnAnimation()
    }

    fun success(): Long = animation?.success() ?: 0L
    fun fail() { animation?.fail() }

    private fun prepareBlur(v: View) {
        val user = v.context.call("getUserId") as? Int ?: return
        if (ActivityManager::class.java.callStatic("getCurrentUser") != user ||
            LockWallpaperTracker.sourceUser != user) return
        val bitmap = LockWallpaperTracker.source ?: return
        val placement = LockWallpaperTracker.placement ?: return
        if (bitmap.isRecycled || placement.isEmpty) return
        val zoom = LockWallpaperTracker.scale
        val cx = v.width * .5f
        val cy = v.height * .5f
        wallpaperRect.set(cx + (placement.left-cx)*zoom,
            cy + (placement.top-cy)*zoom, cx + (placement.right-cx)*zoom,
            cy + (placement.bottom-cy)*zoom)
        val node = RenderNode("LiquidBarCredentialWallpaper")
        node.setPosition(0,0,v.width,v.height)
        val c = node.beginRecording()
        try {
            c.drawColor(Color.BLACK)
            c.drawBitmap(bitmap,null,wallpaperRect,bitmapPaint)
        } finally { node.endRecording() }
        val blur = 32f*v.resources.displayMetrics.density
        node.setRenderEffect(RenderEffect.createBlurEffect(blur,blur,Shader.TileMode.CLAMP))
        blurNode = node
    }

    fun stop() {
        began = -1L
        animation?.reset()
        animation = null
        blurNode?.discardDisplayList()
        blurNode = null
        setVisible(false, false)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || began < 0L || !v.isAttachedToWindow) return
        val elapsed = SystemClock.uptimeMillis() - began
        if (elapsed >= ReferenceFaceMotion.TIMEOUT_MS) return
        val density = v.resources.displayMetrics.density
        val t = (elapsed / 180f).coerceIn(0f,1f)
        val alpha = t*t*(3f-2f*t)
        val node = blurNode
        if (node != null && canvas.isHardwareAccelerated) {
            node.alpha = alpha
            canvas.drawRenderNode(node)
        }
        // Fade to the dark wallpaper look in the screenshot.
        canvas.drawColor(Color.argb((185f*alpha).toInt(),0,0,0))
        val y = v.height * .46f
        if (face) {
            Guard.run("FaceUnlockVisual.sourceAnimation", Unit) {
                animation?.draw(canvas,v.width*.5f,y-49f*density,62f*density)
            }
        }
        label?.let {
            textPaint.textSize = 17f * v.resources.displayMetrics.scaledDensity
            textPaint.alpha = (232f*alpha).toInt()
            canvas.drawText(it,v.width*.5f,y-(textPaint.ascent()+textPaint.descent())*.5f,textPaint)
        }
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
