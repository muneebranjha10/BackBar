package com.backbar.crystal.xposed.navbar

import kotlin.math.cos

/**
 * Extracted Dynamic Motion defaults (o.d41 / o.y41.Il / compact preview).
 * The 5s limit is the LiquidBar integration's visual timeout, not an
 * authentication delay. Actual native state can terminate the display earlier.
 */
internal object ReferenceFaceMotion {
    const val VIEWPORT = 172f
    const val GLYPH_DP = 24f
    const val CAPSULE_WIDTH_DP = 126f
    const val CAPSULE_HEIGHT_DP = 35f
    const val ENTER_MS = 200L
    const val EXIT_MS = 300L
    const val BREATH_MS = 867L
    const val TIMEOUT_MS = 5000L

    fun breath(elapsed: Long): Float {
        val t = elapsed.coerceAtLeast(0L) % BREATH_MS
        val wave = .5f - .5f * cos(2.0 * Math.PI * t / BREATH_MS).toFloat()
        return .955f + .045f * wave
    }

    fun opacity(elapsed: Long): Float {
        if (elapsed < 0L || elapsed >= TIMEOUT_MS) return 0f
        return minOf((elapsed.toFloat() / ENTER_MS).coerceIn(0f, 1f),
            ((TIMEOUT_MS - elapsed).toFloat() / EXIT_MS).coerceIn(0f, 1f))
    }
}
