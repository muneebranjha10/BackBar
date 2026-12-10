package com.backbar.crystal.xposed.glass

import kotlin.math.sqrt

/** Bound aggregate crop resolution, not the number of individual surfaces. */
internal object CaptureBudget {
    fun scale(requested: Float, pixels: Long, fpsCap: Int): Float {
        val safe = if (requested.isFinite()) requested.coerceIn(.25f,.75f) else .25f
        if (pixels <= 0L) return .25f
        val budget = when (fpsCap) {
            in 1..30 -> 800_000.0
            in 31..60 -> 1_500_000.0
            else -> 2_500_000.0
        }
        return minOf(safe,sqrt(budget/pixels.toDouble()).toFloat()).coerceAtLeast(.25f)
    }
}
