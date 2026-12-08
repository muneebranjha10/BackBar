package com.backbar.crystal.domain.model

/** Clear is exactly the existing material. Tinted increases opacity, not blur or motion. */
object GlobalGlassTint {
    fun fraction(percent: Float): Float = if (percent.isFinite()) (percent/100f).coerceIn(0f,1f) else 0f
    fun opacity(base: Float, amount: Float): Float {
        val safeBase = if (base.isFinite()) base.coerceIn(0f,1f) else 0f
        val safeAmount = if (amount.isFinite()) amount.coerceIn(0f,1f) else 0f
        return safeBase + (1f-safeBase)*safeAmount*.60f
    }
}
