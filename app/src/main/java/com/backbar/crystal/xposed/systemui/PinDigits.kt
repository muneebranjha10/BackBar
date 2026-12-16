package com.backbar.crystal.xposed.systemui

import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Only the two static labels inside a verified Samsung number key. */
internal class PinDigits private constructor(
    private val number: TextView, private val letters: TextView?, private val pixels: Float
) {
    private val font = number.typeface
    private val size = number.textSize
    private val gravity = number.gravity
    private val padding = number.includeFontPadding
    private val lettersAlpha = letters?.alpha
    private var active = false

    fun apply() {
        if (!active) {
            active = true
            number.typeface = face
            number.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels)
            number.includeFontPadding = false
            number.gravity = Gravity.CENTER
            letters?.alpha = 0f
        }
        // Center the actual label after NumPadKey lays out its two lines.
        // Its measured width comes from Android's shaping of the system glyph.
        val key = number.parent as? View ?: return
        val w = number.measuredWidth
        val h = number.measuredHeight
        if (w <= 0 || h <= 0) return
        val x = (key.width - w) / 2
        val y = (key.height - h) / 2
        if (number.left != x || number.top != y || number.width != w || number.height != h)
            number.layout(x, y, x+w, y+h)
    }

    fun restore() {
        if (!active) return
        active = false
        if (letters != null && lettersAlpha != null && letters.alpha == 0f) letters.alpha = lettersAlpha
        if (number.typeface == face) number.typeface = font
        if (number.textSize == pixels) number.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        if (number.gravity == Gravity.CENTER) number.gravity = gravity
        if (!number.includeFontPadding) number.includeFontPadding = padding
        number.requestLayout()
    }

    companion object {
        private val face by lazy { Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 455, false) }
        fun find(key: ViewGroup, digitId: Int, lettersId: Int, pixels: Float): PinDigits? {
            if (digitId == 0) return null
            val number = key.findViewById<View>(digitId) as? TextView ?: return null
            if (number.parent !== key || number.visibility != View.VISIBLE) return null
            val letters = if (lettersId != 0) key.findViewById<View>(lettersId) as? TextView else null
            if (letters != null && letters.parent !== key) return null
            return PinDigits(number, letters, pixels)
        }
    }
}
