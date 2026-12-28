package com.backbar.crystal.xposed.systemui

import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Only the two static labels in a verified Samsung number button.
 * Keep Samsung's key order and shuffle. Localize only the painted numeral.
 * Never derive a digit from position or inspect the entry indicator.
 */
internal class PinDigits private constructor(
    private val number: TextView, private val letters: TextView?, private val pixels: Float, face: Typeface,
    private val ios: Boolean
) {
    private val typography = PinTypeStyle(number, face, pixels, if (ios) 0f else pixels * (1.2f / 88f))
    // A decorative legend on the existing number button. Only consult the
    // permanent numeral label, never the entry field or the pressed sequence.
    private val legend = if (ios) PinLegend(face) else null
    private val originalTransform = number.transformationMethod
    private val english = object : android.text.method.TransformationMethod {
        override fun getTransformation(source: CharSequence, view: View) = IosPin.englishLabel(source)
        override fun onFocusChanged(view: View, source: CharSequence, focused: Boolean,
                                    direction: Int, rect: Rect?) = Unit
    }
    private val gravity = number.gravity
    private val padding = number.includeFontPadding
    private val inset = Rect(number.paddingLeft, number.paddingTop, number.paddingRight, number.paddingBottom)
    private val colors = number.textColors
    private val originalShader = number.paint.shader
    private val oldShadow = number.shadowRadius
    private val oldDx = number.shadowDx
    private val oldDy = number.shadowDy
    private val oldShadowColor = number.shadowColor
    private val opacity = number.alpha
    private val lettersAlpha = letters?.alpha
    private val glyph = Rect()
    private var active = false
    private var target = 0

    fun apply(): Boolean {
        val key = number.parent as? View ?: return false
        if (!number.isShown || key.width <= 0 || key.height <= 0) return false
        if (!active) {
            active = true
            if (ios && originalTransform == null) number.transformationMethod = english
            typography.apply()
            if (legend != null) key.overlay.add(legend)
            number.includeFontPadding = false
            number.setPadding(0, 0, 0, 0)
            number.gravity = Gravity.CENTER
            if (ios) number.setShadowLayer(pixels * .038f, 0f, pixels * .011f, 0x85000000.toInt())
            else number.setShadowLayer(pixels * .072f, 0f, pixels * .018f, 0xC0000000.toInt())
        }
        if (number.paint.shader != null) {
            number.paint.shader = null
            number.invalidate()
        }
        if (number.currentTextColor != Color.WHITE || number.textColors.isStateful)
            number.setTextColor(Color.WHITE)
        if (number.alpha != 1f) number.alpha = 1f
        // A WRAP_CONTENT measure from before the font change can be zero
        // or too narrow. Re-measure the original label in a square cell.
        target = PinLegibility.cell(key.width, key.height)
        if (target <= 0) return false
        val exact = View.MeasureSpec.makeMeasureSpec(target, View.MeasureSpec.EXACTLY)
        number.measure(exact, exact)
        if (legend != null) {
            legend.update(number.text, key.width, key.height)
        }
        pinnedLayout(key)
        if (!readable()) return false
        // Never remove the second line before the primary label is ready.
        if (letters != null && letters.alpha != 0f) letters.alpha = 0f
        return true
    }

    private fun pinnedLayout(key: View) {
        number.paint.getTextBounds("8", 0, 1, glyph)
        val left = (key.width - target) / 2
        val middle = (key.height - target) / 2
        if (number.width != target || number.height != target || number.isLayoutRequested)
            number.layout(left, middle, left + target, middle + target)
        val offset = if (number.baseline < 0 || glyph.isEmpty) 0 else
            (target / 2 - number.baseline - glyph.centerY()).coerceIn(-target/10, target/10)
        val top = middle + offset - if (legend?.hasGroup == true) (key.height * .10f).toInt() else 0
        if (number.top != top || number.left != left)
            number.layout(left, top, left + target, top + target)
    }

    fun readable(): Boolean {
        if (legend != null && !legend.matches(number.text)) return false
        val lines = number.layout ?: return false
        if (!number.isShown || number.alpha < .99f || number.transitionAlpha <= 0f ||
            number.currentTextColor != Color.WHITE || number.paint.shader != null || number.width != target ||
            number.height != target || lines.lineCount != 1 || lines.getEllipsisCount(0) > 0) return false
        return PinLegibility.fits(target, lines.getLineWidth(0), number.baseline, glyph.top, glyph.bottom)
    }

    fun restore() {
        if (!active) return
        active = false
        if (letters != null && lettersAlpha != null && letters.alpha == 0f) letters.alpha = lettersAlpha
        if (legend != null) (number.parent as? View)?.overlay?.remove(legend)
        if (number.transformationMethod === english) number.transformationMethod = originalTransform
        typography.restore()
        if (number.gravity == Gravity.CENTER) number.gravity = gravity
        number.includeFontPadding = padding
        number.setPadding(inset.left, inset.top, inset.right, inset.bottom)
        if (number.paint.shader == null) number.paint.shader = originalShader
        number.setTextColor(colors)
        number.setShadowLayer(oldShadow, oldDx, oldDy, oldShadowColor)
        if (number.alpha == 1f) number.alpha = opacity
        number.requestLayout()
    }

    companion object {
        fun find(key: ViewGroup, digitId: Int, lettersId: Int, pixels: Float, face: Typeface, ios: Boolean = false): PinDigits? {
            if (digitId == 0) return null
            val number = key.findViewById<View>(digitId) as? TextView ?: return null
            if (number.parent !== key || number.visibility != View.VISIBLE) return null
            val letters = if (lettersId != 0) key.findViewById<View>(lettersId) as? TextView else null
            if (letters != null && (letters.parent !== key || letters === number)) return null
            return PinDigits(number, letters, pixels, face, ios)
        }
    }
}
