package com.backbar.crystal.xposed.systemui

import kotlin.math.roundToInt

/** Portrait phone coordinates, independent of the original Samsung row sizes. */
internal class PinLayoutSpec private constructor(
    val width: Int, val height: Int, val diameter: Int, val lift: Int,
    private val compression: Int
) {
    val promptY = (height * .229f).roundToInt()
    val dotsY = (height * PinReference.DOT_LINE).roundToInt()
    val fontPixels = minOf(width * (88f / 1080f), diameter * (88f / 203f))
    val promptPixels = width * (60f / 1080f)
    val emergencyPixels = width * (42f / 1080f)
    val rimPixels = diameter * (3.2f / 203f)
    val emergencyY = (height * .933f).roundToInt()
    val adjusted = lift != 0 || compression != 0 || diameter != (width * .1875f).roundToInt()
    fun x(col: Int) = (width * (col + 1) * .25f).roundToInt()
    fun y(row: Int) = ((PinReference.FIRST + row * ((PinReference.LAST -
        PinReference.FIRST) / 3f)) * height).roundToInt() - lift - (compression * row / 3f).roundToInt()
    fun left(col: Int) = x(col) - diameter / 2
    fun top(row: Int) = y(row) - diameter / 2
    val first = top(0)
    val bottom = top(3) + diameter
    val inputTop = first - (diameter * .32f).roundToInt()

    /** Fit a native multiline warning without resetting the key or dot animations. */
    fun messageTop(minY: Int, maxY: Int, size: Int): Int? {
        if (minY < 0 || maxY > dotsY || size < 0 || size > maxY - minY) return null
        return (promptY - size / 2).coerceIn(minY, maxY - size)
    }

    companion object {
        fun create(width: Int, height: Int, density: Float, safeBottom: Int): PinLayoutSpec? {
            if (width <= 0 || height <= 0 || height.toFloat() / width !in 1.82f..2.5f ||
                !density.isFinite() || density <= 0f || safeBottom !in 1..height) return null
            val nominal = (width * .1875f).roundToInt()
            // First try an unmodified grid, then a shared offset, then
            // tighter row gaps. Shrink circles only as a last resort.
            for (d in nominal downTo (nominal * .84f).roundToInt()) {
                if (d < density * 48f) return null
                val ideal = PinLayoutSpec(width, height, d, 0, 0)
                val need = (ideal.bottom + (d * .18f).roundToInt() - safeBottom).coerceAtLeast(0)
                val room = ideal.inputTop - ideal.dotsY - (d * .47f).roundToInt()
                if (room < 0) continue
                val lift = minOf(need, room)
                val plan = PinLayoutSpec(width, height, d, lift, need - lift)
                if ((0..2).all { plan.y(it+1) - plan.y(it) >= d * 1.12f }) return plan
            }
            return null
        }
    }
}
