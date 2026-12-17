package com.backbar.crystal.xposed.systemui

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference

/** Decorative heading in the same coordinate space as the card deck. */
internal class StackHeader(group: ViewGroup, private val samsungClock: () -> View?) : Drawable() {
    private val d = group.resources.displayMetrics.density
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 23f * d * group.resources.configuration.fontScale.coerceIn(.9f, 1.28f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(4*d, 0f, d, 0x88000000.toInt())
    }
    private val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.65f*d
    }
    private var opacity = 0f
    private var attached = false
    private var clock = WeakReference(samsungClock() ?: listOf("keyguard_clock_container", "keyguard_clock_switch",
        "lockscreen_clock_view", "keyguard_clock_view").firstNotNullOfOrNull { name ->
        val id = PinPanelFit.systemId(group, name)
        if (id == 0) null else group.rootView.findViewById<View>(id)
    })
    private var assigned = 1f
    private fun scale(f: Float) {
        val v = clock.get()?.takeIf { it.isAttachedToWindow } ?: run {
            if (f == 0f) return
            val current = samsungClock() ?: return
            clock = WeakReference(current)
            assigned = 1f
            current
        }
        if (v.scaleX != assigned || v.scaleY != assigned || v.height <= 0 ||
            v.height > v.rootView.height*.52f) return
        assigned = 1f - .31f*f
        if (v.scaleX != assigned) { v.scaleX = assigned; v.scaleY = assigned }
    }
    fun update(group: ViewGroup, hit: Rect, progress: Float) {
        scale(progress)
        val top = hit.top - (52*d).toInt()
        val alpha = ((progress-.18f)/.82f).coerceIn(0f, 1f)
        if (alpha == 0f || top < 0 || hit.width() < 180*d) {
            hide(group)
            return
        }
        setBounds(hit.left, top, hit.right, hit.top)
        if (!attached) { group.overlay.add(this); attached = true }
        if (opacity != alpha) { opacity = alpha; invalidateSelf() }
    }
    fun closeAt(x: Float, y: Float) = attached && opacity > .94f &&
        x in (bounds.right - 52*d)..bounds.right.toFloat() &&
        y in bounds.top.toFloat()..bounds.bottom.toFloat()
    private fun hide(group: ViewGroup) {
        if (attached) group.overlay.remove(this)
        attached = false
    }
    fun reset(group: ViewGroup?) {
        if (group != null) hide(group)
        scale(0f)
    }
    override fun draw(c: Canvas) {
        val x = bounds.right - 23*d
        val y = bounds.exactCenterY()
        val a = (opacity*255).toInt()
        label.color = Color.WHITE
        label.alpha = a
        val title = "Notification Center"
        label.textScaleX = 1f
        label.textScaleX = minOf(1f, (bounds.width()-64*d)/label.measureText(title))
        c.drawText(title, bounds.left+6*d, y-(label.ascent()+label.descent())/2f, label)
        circle.color = Color.argb(a/3, 75, 75, 85)
        circle.style = Paint.Style.FILL
        c.drawCircle(x, y, 16*d, circle)
        circle.color = Color.argb(a/2, 255, 255, 255)
        circle.style = Paint.Style.STROKE
        circle.strokeWidth = .7f*d
        c.drawCircle(x, y, 16*d, circle)
        circle.strokeWidth = 1.65f*d
        circle.alpha = a
        val w = 4.6f*d
        c.drawLine(x-w,y-w,x+w,y+w,circle)
        c.drawLine(x+w,y-w,x-w,y+w,circle)
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
