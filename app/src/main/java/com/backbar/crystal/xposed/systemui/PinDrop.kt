package com.backbar.crystal.xposed.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import kotlin.math.roundToInt

/** Decoration below the native dot box. No editable field or credential state. */
internal class PinDrop(private val panel: ViewGroup) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var radius = 0f
    private var spacing = 0f
    private var center = 0f
    private var startY = 0f
    private var distance = 0f
    private var elapsed = 0f
    private var opacity = 255
    private var motion: ValueAnimator? = null

    fun start(box: ViewGroup, firstKeyTop: Float) {
        stop()
        if (!box.isShown || box.width <= 0 || box.height <= 0 || panel.height <= panel.width) return
        val origin = IntArray(2)
        val location = IntArray(2)
        panel.getLocationOnScreen(origin)
        box.getLocationOnScreen(location)
        val top = (location[1] - origin[1]).toFloat()
        val width = minOf(panel.width, box.width).toFloat()
        center = location[0] - origin[0] + box.width * .5f
        radius = minOf(width * .0134f, 6f * panel.resources.displayMetrics.density)
        spacing = width * .061f
        // Draw over the decorative strip only. Leave the OEM message,
        // native digit indicators and keys free of moving particles.
        startY = top + box.height + radius
        val ideal = panel.rootView.height * PinReference.DOT_LINE - origin[1]
        if (ideal in startY..(firstKeyTop - 5f * radius)) startY = ideal
        distance = minOf(firstKeyTop - startY - radius * 2f, panel.rootView.height * .061f)
        if (radius <= 0f || distance < radius * 2f || startY < 0f || center !in 0f..panel.width.toFloat()) return
        setBounds(0, 0, panel.width, panel.height)
        elapsed = 0f
        panel.overlay.add(this)
        val next = ValueAnimator.ofFloat(0f, PinReference.DROP_MS.toFloat())
        motion = next
        next.duration = PinReference.DROP_MS
        next.interpolator = LinearInterpolator()
        next.addUpdateListener {
            elapsed = it.animatedValue as Float
            invalidateSelf()
        }
        next.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (motion === animation) {
                    motion = null
                    panel.overlay.remove(this@PinDrop)
                }
            }
        })
        next.start()
    }

    fun stop() {
        motion?.cancel()
        motion = null
        panel.overlay.remove(this)
    }

    override fun draw(canvas: Canvas) {
        if (motion == null) return
        for (index in 0 until PinReference.DOTS) {
            val p = PinReference.dot(index, elapsed)
            if (p.alpha <= 0f) continue
            val x = center + p.x * spacing
            val y = startY + p.y * distance
            paint.alpha = (opacity * p.alpha * .16f).roundToInt()
            canvas.drawCircle(x, y, radius * 1.55f, paint)
            paint.alpha = (opacity * p.alpha).roundToInt()
            canvas.drawCircle(x, y, radius, paint)
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
