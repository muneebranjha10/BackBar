package com.backbar.crystal.xposed.navbar

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import java.lang.ref.WeakReference
import kotlin.math.sin

/**
 * Visual adaptation of Dynamic Motion 2.5.1's Canvas face_id modes.
 * No authentication, no simulated successful verification, no input handling.
 * The actual keyguard state owns the lifetime, with a five-second upper bound.
 */
internal class FaceUnlockVisual(root: View) : Drawable() {
    private val owner = WeakReference(root)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private var began = -1L
    private var verifying = false
    private val tick = Runnable { invalidateSelf(); owner.get()?.postInvalidateOnAnimation() }

    fun start(faceRunning: Boolean) {
        val v = owner.get() ?: return
        began = SystemClock.uptimeMillis()
        verifying = faceRunning
        setBounds(0, 0, v.width, v.height)
        setVisible(true, false)
        invalidateSelf()
        v.postInvalidateOnAnimation()
    }
    fun updateNativeState(faceRunning: Boolean) {
        if (began < 0L) return
        if (verifying != faceRunning) {
            verifying = faceRunning
            invalidateSelf()
        }
    }
    fun stop() {
        began = -1L
        unscheduleSelf(tick)
        if (isVisible) setVisible(false, false)
    }
    override fun draw(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || began < 0L || !v.isAttachedToWindow) return
        val elapsed = SystemClock.uptimeMillis() - began
        if (elapsed >= 5000L) { stop(); return }
        val density = v.resources.displayMetrics.density
        val cx = bounds.exactCenterX()
        val cy = bounds.height() * .28f
        val intro = (elapsed / 220f).coerceIn(0f, 1f)
        val outro = ((5000L - elapsed) / 180f).coerceIn(0f, 1f)
        val opacity = (255 * minOf(intro, outro)).toInt()
        val easing = 1f - (1f - intro) * (1f - intro)
        canvas.save()
        try {
            canvas.translate(cx, cy)
            canvas.scale(density * (.88f + .12f * easing), density * (.88f + .12f * easing))
            paint.style = Paint.Style.FILL
            paint.color = Color.BLACK
            paint.alpha = (opacity * .88f).toInt()
            box.set(-116f, -55f, 116f, 83f)
            canvas.drawRoundRect(box, 29f, 29f, paint)
            // Rounded scanning frame, face linework and rotating trace.
            val phase = (elapsed % 1533L) / 1533f
            val breathe = 1f + .045f * sin(phase * 6.2831853f)
            canvas.save()
            canvas.scale(breathe, breathe)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = 2.6f
            paint.color = 0xFFE3EBF4.toInt()
            paint.alpha = opacity
            for (i in 0..3) {
                canvas.save()
                canvas.rotate(i * 90f)
                path.reset()
                path.moveTo(-27f, -13f)
                path.lineTo(-27f, -21f)
                path.quadTo(-27f, -27f, -21f, -27f)
                path.lineTo(-13f, -27f)
                canvas.drawPath(path, paint)
                canvas.restore()
            }
            canvas.drawLine(-10f, -9f, -10f, -3f, paint)
            canvas.drawLine(10f, -9f, 10f, -3f, paint)
            path.reset()
            path.moveTo(0f, -9f)
            path.lineTo(0f, 4f)
            path.quadTo(0f, 7f, -4f, 7f)
            canvas.drawPath(path, paint)
            path.reset()
            path.moveTo(-11f, 12f)
            path.quadTo(0f, 21f, 11f, 12f)
            canvas.drawPath(path, paint)
            paint.strokeWidth = 2.1f
            paint.color = 0xFF9ABDE8.toInt()
            paint.alpha = (opacity * .8f).toInt()
            box.set(-36f, -36f, 36f, 36f)
            canvas.drawArc(box, phase * 360f - 90f, 85f, false, paint)
            canvas.restore()
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.alpha = opacity
            paint.textSize = 13f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(if (verifying) "Verifying with Face ID" else "Waiting for authentication", 0f, 60f, paint)
        } finally { canvas.restore() }
        unscheduleSelf(tick)
        scheduleSelf(tick, SystemClock.uptimeMillis() + 16L)
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
