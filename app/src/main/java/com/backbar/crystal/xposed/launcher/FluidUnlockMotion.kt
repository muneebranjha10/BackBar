package com.backbar.crystal.xposed.launcher

import kotlin.math.exp
import kotlin.math.sin

/** Adapted from the uploaded FluidMotion fly-in defaults: 3x scale, 180ms
 * arrival, 1000ms settle, 40ms row delay, fast fade. Pure visual math.
 */
internal object FluidUnlockMotion {
    const val FLY_MS = 180L
    const val SETTLE_MS = 1000L
    const val ROW_DELAY_MS = 40L
    const val STAGGER_MS = 100L
    const val MAX_DELAY_MS = 380L

    fun delay(row: Int, columnFraction: Float): Long =
        (row.coerceAtLeast(0) * ROW_DELAY_MS + (columnFraction.coerceIn(0f, 1f) * STAGGER_MS).toLong())
            .coerceIn(0L, MAX_DELAY_MS)

    /** A fast exponential arrival, then a small damped overshoot. */
    fun progress(elapsedMs: Long): Float {
        if (elapsedMs <= 0L) return 0f
        if (elapsedMs < FLY_MS) {
            val t = elapsedMs.toDouble() / FLY_MS
            return ((1.0 - exp(-5.0 * t)) / (1.0 - exp(-5.0))).toFloat()
        }
        val t = (elapsedMs - FLY_MS).toDouble() / SETTLE_MS
        if (t >= 1.0) return 1f
        return (1.0 + .035 * exp(-7.0 * t) * sin(6.283185307 * 2.3 * t)).toFloat()
    }

    // Reference APK's dock is a separate vertical spring (550ms duration
    // default, bounce 30, launch 300%). This is a bounded analytic port.
    fun dockProgress(elapsedMs: Long): Float {
        if (elapsedMs <= 0L) return 0f
        if (elapsedMs >= 1000L) return 1f
        val t = elapsedMs / 550.0
        return (1.0 - exp(-5.0*t)*(kotlin.math.cos(7.0*t)+5.0/7.0*sin(7.0*t)))
            .toFloat().coerceIn(0f,1.12f)
    }

    fun scale(progress: Float): Float = (3f - 2f * progress).coerceIn(.85f, 3f)
    fun alpha(progress: Float): Float = (progress * 4f).coerceIn(0f, 1f)
}
