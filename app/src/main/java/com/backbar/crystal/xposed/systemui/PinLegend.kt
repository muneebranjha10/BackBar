package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable

internal class PinLegend(face: Typeface) : Drawable() {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(face, 500, false)
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        letterSpacing = .115f
    }
    private var group = ""
    val hasGroup get() = group.isNotEmpty()
    fun matches(label: CharSequence) = group == IosPin.legend(label)

    fun update(label: CharSequence, width: Int, height: Int) {
        val next = IosPin.legend(label)
        if (next == group && width == bounds.width() && height == bounds.height()) return
        group = next
        setBounds(0, 0, width, height)
        ink.textSize = width * .149f
        ink.setShadowLayer(width * .025f, 0f, width * .008f, 0x66000000)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (hasGroup) canvas.drawText(group, bounds.exactCenterX(), bounds.height() * .738f, ink)
    }
    override fun setAlpha(alpha: Int) { ink.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { ink.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
