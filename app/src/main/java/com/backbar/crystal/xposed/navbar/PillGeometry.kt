package com.backbar.crystal.xposed.navbar

import kotlin.math.roundToInt

/** Original NavBar 0.9.3 short-edge proportions; clamp to the native drawing area. */
internal object PillGeometry {
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)
    fun calculate(shortEdge: Int, width: Int, height: Int, landscape: Boolean): Box? {
        if (shortEdge <= 0 || width <= 0 || height <= 0 || width < height) return null
        val target = (shortEdge * (if (landscape) 52 else 35) / 100f).roundToInt()
        val w = minOf(width, target).coerceAtLeast(1)
        val h = minOf(height, (shortEdge * 127 / 10000f).roundToInt().coerceAtLeast(2))
        val margin = (shortEdge * (if (landscape) 5 else 8) / 393f).roundToInt().coerceIn(0, height - h)
        val left = (width - w) / 2f
        val bottom = (height - margin).toFloat()
        return Box(left, bottom - h, left + w, bottom)
    }
}
