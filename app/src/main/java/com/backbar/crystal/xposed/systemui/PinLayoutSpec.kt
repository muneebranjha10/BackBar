package com.backbar.crystal.xposed.systemui

import kotlin.math.roundToInt

/** Portrait phone coordinates, independent of the original Samsung row sizes. */
internal class PinLayoutSpec private constructor(
    val width: Int, val height: Int, val diameter: Int, val lift: Int,
    private val compression: Int, private val ios: Boolean, private val lowerRows: Boolean
) {
    val promptY = (height * (if (ios) 314f / 1536f else .229f)).roundToInt()
    val dotsY = (height * (if (ios) 429f / 1536f else PinReference.DOT_LINE)).roundToInt()
    val fontPixels = if (ios) diameter * (64f / 135.5f) else minOf(width * (88f / 1080f), diameter * (88f / 203f))
    val promptPixels = width * (if (ios) 42f / 709f else 60f / 1080f)
    val emergencyPixels = width * (if (ios) 34f / 709f else 42f / 1080f)
    val rimPixels = diameter * (3.2f / 203f)
    val emergencyY = (height * (if (ios) 1399f / 1536f else .933f)).roundToInt()
    val adjusted = lift != 0 || compression != 0 || diameter != (width * (if (ios) 135.5f / 709f else .1875f)).roundToInt()
    fun x(col: Int) = (width * (if (ios) .5f + (col - 1) * (180f / 709f) else (col + 1) * .25f)).roundToInt()
    fun y(row: Int) = (height * (if (ios && !lowerRows) (614f + row * (520f / 3f)) / 1536f
        else PinReference.FIRST + row * ((PinReference.LAST - PinReference.FIRST) / 3f))).roundToInt() - lift - (compression * row / 3f).roundToInt()
    fun left(col: Int) = x(col) - diameter / 2
    fun top(row: Int) = y(row) - diameter / 2
    val spacing = minOf((0..1).minOf { x(it + 1) - x(it) }, (0..2).minOf { y(it + 1) - y(it) })
    val first = top(0)
    val bottom = top(3) + diameter
    val inputTop = first - (diameter * (if (ios) .1f else .32f)).roundToInt()

    /** Fit a native multiline warning without resetting the key or dot animations. */
    fun messageTop(minY: Int, maxY: Int, size: Int): Int? {
        if (minY < 0 || maxY > dotsY || size < 0 || size > maxY - minY) return null
        return (promptY - size / 2).coerceIn(minY, maxY - size)
    }

    companion object {
        fun create(width: Int, height: Int, density: Float, safeBottom: Int, ios: Boolean = false,
                   lowerRows: Boolean = false): PinLayoutSpec? {
            if (width <= 0 || height <= 0 || height.toFloat() / width !in 1.82f..2.5f ||
                !density.isFinite() || density <= 0f || safeBottom !in 1..height) return null
            val nominal = (width * (if (ios) 135.5f / 709f else .1875f)).roundToInt()
            // First try an unmodified grid, then a shared offset, then
            // tighter row gaps. Shrink circles only as a last resort.
            for (d in nominal downTo (nominal * .84f).roundToInt()) {
                if (d < density * 48f) return null
                val ideal = PinLayoutSpec(width, height, d, 0, 0, ios, lowerRows)
                val need = (ideal.bottom + (d * .18f).roundToInt() - safeBottom).coerceAtLeast(0)
                val room = ideal.inputTop - ideal.dotsY - (d * .47f).roundToInt()
                if (room < 0) continue
                val lift = minOf(need, room)
                val plan = PinLayoutSpec(width, height, d, lift, need - lift, ios, lowerRows)
                if ((0..2).all { plan.y(it+1) - plan.y(it) >= d * 1.12f }) return plan
            }
            return null
        }
    }
}
