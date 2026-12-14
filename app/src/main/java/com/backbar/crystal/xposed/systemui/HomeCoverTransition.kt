package com.backbar.crystal.xposed.systemui

internal object HomeCoverTransition {
    fun shift(fraction: Float,height: Float): Float =
        if (!fraction.isFinite() || !height.isFinite() || height <= 0f) 0f
        else (fraction.coerceIn(0f,1f)-1f)*height
    fun opacity(fraction: Float): Float {
        if (!fraction.isFinite()) return 0f
        val f = fraction.coerceIn(0f,1f)
        val t = minOf(f/.10f,(1f-f)/.12f,1f).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }
}
