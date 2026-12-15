package com.backbar.crystal.xposed.navbar

import kotlin.math.roundToInt

/** Original NavBar 0.9.3 short-edge proportions; clamp to the native drawing area. */
internal object PillGeometry {
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)
    /** Full-height portrait windows are intentionally taller than wide.
     * Compute a local bottom strip using native capsule geometry, then translate.
     */
    fun calculateKeyguard(shortEdge: Int, width: Int, height: Int): Box? {
        if (shortEdge <= 0 || width <= 0 || height <= 0) return null
        val strip = minOf(width, height, (shortEdge * .10f).roundToInt().coerceAtLeast(1))
        val local = calculate(shortEdge, width, strip, false) ?: return null
        val offset = height - strip
        return Box(local.left, local.top + offset, local.right, local.bottom + offset)
    }

    /** Keep the cover handle inside the launcher touchable region.
     * The mandatory system navigation area remains owned by Android.
     */
    fun calculateCoverHandle(shortEdge: Int,width: Int,height: Int,
        reservedBottom: Int,density: Float): Box? {
        val box=calculateKeyguard(shortEdge,width,height) ?: return null
        if(!density.isFinite() || density<=0f) return null
        val safeBottom=height-reservedBottom.coerceIn(0,height)-8f*density
        val lift=maxOf(0f,box.bottom-safeBottom)
        if(box.top-lift<0f) return null
        return Box(box.left,box.top-lift,box.right,box.bottom-lift)
    }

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
