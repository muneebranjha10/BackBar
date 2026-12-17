package com.backbar.crystal.xposed.systemui

import android.graphics.Rect
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Style the two static labels of an existing number key. Never infer
 * numbers from row positions, including on randomized layouts. */
internal class PinDigits private constructor(
    private val number: TextView, private val letters: TextView?, pixels: Float, face: Typeface
) {
    private val typography = PinTypeStyle(number, face, pixels, pixels * (1.2f / 88f))
    private val gravity = number.gravity
    private val padding = number.includeFontPadding
    private val lettersAlpha = letters?.alpha
    private val glyph = Rect()
    private var active = false

    fun apply() {
        if (!active) {
            active = true
            typography.apply()
            number.includeFontPadding = false
            number.gravity = Gravity.CENTER
            letters?.alpha = 0f
            // Static reference cap height, independent of the button's label.
            number.paint.getTextBounds("8", 0, 1, glyph)
        }
        val key = number.parent as? View ?: return
        val w = number.measuredWidth
        val h = number.measuredHeight
        if (w <= 0 || h <= 0) return
        val x = (key.width - w) / 2
        val center = if (number.baseline >= 0 && !glyph.isEmpty)
            number.baseline + glyph.centerY() else h / 2
        val y = key.height / 2 - center
        if (number.left != x || number.top != y || number.width != w || number.height != h)
            number.layout(x, y, x+w, y+h)
    }

    fun restore() {
        if (!active) return
        active = false
        if (letters != null && lettersAlpha != null && letters.alpha == 0f) letters.alpha = lettersAlpha
        typography.restore()
        if (number.gravity == Gravity.CENTER) number.gravity = gravity
        if (!number.includeFontPadding) number.includeFontPadding = padding
        number.requestLayout()
    }

    companion object {
        fun find(key: ViewGroup, digitId: Int, lettersId: Int, pixels: Float, face: Typeface): PinDigits? {
            if (digitId == 0) return null
            val number = key.findViewById<View>(digitId) as? TextView ?: return null
            if (number.parent !== key || number.visibility != View.VISIBLE) return null
            val letters = if (lettersId != 0) key.findViewById<View>(lettersId) as? TextView else null
            if (letters != null && letters.parent !== key) return null
            return PinDigits(number, letters, pixels, face)
        }
    }
}
