package com.backbar.crystal.xposed.navbar

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import android.view.View
import java.lang.ref.WeakReference

/** Video-style standalone white face glyph. No capsule, fake checkmark, or input overlay. */
internal class FaceUnlockVisual(root: View) : Drawable() {
    private val owner = WeakReference(root)
    private val glyph = ReferenceFaceGlyph()
    private var began = -1L
    private var logged = false
    private val tick = Runnable { invalidateSelf(); owner.get()?.postInvalidateOnAnimation() }

    fun start(faceRunning: Boolean) {
        val v = owner.get() ?: return
        if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0) return
        began = SystemClock.uptimeMillis()
        logged = false
        setBounds(0, 0, v.width, v.height)
        setVisible(true, false)
        invalidateSelf()
        v.postInvalidateOnAnimation()
        Log.i("LiquidBarFaceSwipe", "Glyph requested; native face running=$faceRunning")
    }

    fun stop() {
        began = -1L
        unscheduleSelf(tick)
        setVisible(false, false)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val v = owner.get() ?: return
        if (!isVisible || began < 0L || !v.isAttachedToWindow) return
        val elapsed = SystemClock.uptimeMillis() - began
        if (elapsed >= ReferenceFaceMotion.TIMEOUT_MS) return
        val density = v.resources.displayMetrics.density
        val animate = ValueAnimator.areAnimatorsEnabled()
        val alpha = if (animate) (255f * ReferenceFaceMotion.opacity(elapsed)).toInt() else 255
        // Video: centered immediately below the status bar, about 8% of screen height.
        val cy = maxOf(v.height * .08f, 44f * density)
        glyph.draw(canvas, v.width / 2f, cy, ReferenceFaceMotion.GLYPH_DP * density,
            alpha, if (animate) ReferenceFaceMotion.breath(elapsed) else 1f)
        if (!logged && alpha > 0) {
            logged = true
            Log.i("LiquidBarFaceSwipe", "GLYPH_DRAWN")
        }
        unscheduleSelf(tick)
        scheduleSelf(tick, SystemClock.uptimeMillis() + if (animate) 16L else 100L)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
