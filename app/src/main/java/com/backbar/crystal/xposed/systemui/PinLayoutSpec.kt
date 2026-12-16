package com.backbar.crystal.xposed.systemui

import kotlin.math.roundToInt

/** Portrait phone coordinates, independent of the original Samsung row sizes. */
internal data class PinLayoutSpec private constructor(
    val width: Int, val height: Int, val diameter: Int, val lift: Int
) {
    val promptY = (height * .229f).roundToInt()
    val dotsY = (height * PinReference.DOT_LINE).roundToInt()
    val fontPixels = width * .0833f
    val emergencyY = (height * .933f).roundToInt()
    fun x(col: Int) = (width * (col + 1) * .25f).roundToInt()
    fun y(row: Int) = ((PinReference.FIRST + row * ((PinReference.LAST -
        PinReference.FIRST) / 3f)) * height).roundToInt() - lift
    fun left(col: Int) = x(col) - diameter / 2
    fun top(row: Int) = y(row) - diameter / 2
    val first = top(0)
    val bottom = top(3) + diameter
    val inputTop = first - (diameter * .32f).roundToInt()

    companion object {
        fun create(width: Int, height: Int, density: Float, safeBottom: Int): PinLayoutSpec? {
            if (width <= 0 || height <= 0 || height.toFloat() / width !in 1.82f..2.5f ||
                !density.isFinite() || density <= 0f || safeBottom !in 1..height) return null
            val d = (width * .1875f).roundToInt()
            if (d < density * 48f) return null
            val ideal = PinLayoutSpec(width, height, d, 0)
            // Prefer a common offset to distorting the reference circle or spacing.
            val lift = (ideal.bottom + (d * .18f).roundToInt() - safeBottom).coerceAtLeast(0)
            val plan = ideal.copy(lift = lift)
            if (plan.inputTop < plan.dotsY + d * .47f ||
                (0..2).any { plan.y(it+1) - plan.y(it) < d * 1.12f }) return null
            return plan
        }
    }
}
