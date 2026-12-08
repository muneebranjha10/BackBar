package com.backbar.crystal.domain.model

/** Clear is exactly the existing material. Tinted increases opacity, not blur or motion. */
object GlobalGlassTint {
    fun fraction(percent: Float): Float = if (percent.isFinite()) (percent/100f).coerceIn(0f,1f) else 0f
    fun opacity(base: Float, amount: Float): Float =
        base.coerceIn(0f,1f) + (1f-base.coerceIn(0f,1f)) * amount.coerceIn(0f,1f) * .60f
}
