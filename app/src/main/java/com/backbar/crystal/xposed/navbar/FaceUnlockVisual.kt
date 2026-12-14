package com.backbar.crystal.xposed.navbar

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import android.view.View
import java.lang.ref.WeakReference

/**
 * Dynamic Motion reference face_id vector, with the original capsule
 * proportions and scan-breathing constants. The extra status text and
 * placement belong to LiquidBar. Never simulate authentication completion.
 */
internal class FaceUnlockVisual(root: View) : Drawable() {
    private val owner = WeakReference(root)
    private val glyph = ReferenceFaceGlyph()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var began = -1L
    private var verifying = false
    private var logged = false
    private val tick = Runnable { invalidateSelf(); owner.get()?.postInvalidateOnAnimation() }

    fun start(faceRunning: Boolean) {
        val v = owner.get() ?: return
        if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0 || began >= 0L) return
        began = SystemClock.uptimeMillis()
        verifying = faceRunning
        logged = false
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
        if (elapsed >= ReferenceFaceMotion.TIMEOUT_MS) { stop(); return }
        val density = v.resources.displayMetrics.density
        val cx = v.width / 2f
        val cy = v.height * .28f
        val animate = ValueAnimator.areAnimatorsEnabled()
        val opacity = if (animate) ReferenceFaceMotion.opacity(elapsed) else 1f
        val alpha = (255 * opacity).toInt()
        val halfWidth = ReferenceFaceMotion.CAPSULE_WIDTH_DP * density / 2f
        val halfHeight = ReferenceFaceMotion.CAPSULE_HEIGHT_DP * density / 2f
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        paint.alpha = alpha
        box.set(cx - halfWidth, cy - halfHeight, cx + halfWidth, cy + halfHeight)
        canvas.drawRoundRect(box, halfHeight, halfHeight, paint)
        glyph.draw(canvas, cx, cy, ReferenceFaceMotion.GLYPH_DP * density, alpha,
            if (animate) ReferenceFaceMotion.breath(elapsed) else 1f)
        // This label is requested by the user, not part of the source glyph.
        // It is driven by native face-running state, never a timed fake result.
        paint.color = Color.WHITE
        paint.alpha = alpha
        paint.textSize = 13f * density
        paint.textAlign = Paint.Align.CENTER
        paint.setShadowLayer(2f * density, 0f, density, Color.BLACK)
        canvas.drawText(if (verifying) "Verifying with Face ID" else "Waiting for authentication",
            cx, cy + halfHeight + 19f * density, paint)
        paint.clearShadowLayer()
        if (!logged && alpha > 0) {
            logged = true
            Log.i("LiquidBarLockPill", "Reference Face ID vector DRAWN")
        }
        unscheduleSelf(tick)
        scheduleSelf(tick, SystemClock.uptimeMillis() + if (animate) 16L else 100L)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
