package com.backbar.crystal.xposed.navbar

import kotlin.math.abs

/** Pure geometry for a visual-only bottom swipe. */
internal object PillSwipeMotion {
    fun startsAtBottom(y: Float, bottom: Float, density: Float): Boolean =
        y.isFinite() && bottom.isFinite() && density.isFinite() && density > 0f &&
            y <= bottom && bottom - y <= 80f * density

    fun inLockBand(y: Float, bottom: Float, density: Float, height: Int): Boolean =
        height > 0 && y.isFinite() && bottom.isFinite() && density.isFinite() && density > 0f &&
            y <= bottom && bottom - y <= maxOf(80f*density, .16f*height)

    fun travel(dy: Float, maxTravel: Float): Float =
        if (!dy.isFinite() || !maxTravel.isFinite() || maxTravel <= 0f) 0f
        else (-dy).coerceIn(0f, maxTravel)

    fun isUpwardRelease(dx: Float, dy: Float, density: Float, slop: Float): Boolean =
        dx.isFinite() && dy.isFinite() && density.isFinite() && density > 0f &&
            slop.isFinite() && slop >= 0f &&
            -dy >= maxOf(40f * density, slop) && -dy > abs(dx)
}
