package com.backbar.crystal.xposed.navbar

internal object KeyguardSwipeGeometry {
    fun correction(startY: Float, nativeY: Float, travel: Float): Float {
        if (!startY.isFinite() || !nativeY.isFinite() || !travel.isFinite() || travel <= 0f) return 0f
        return (startY - travel - nativeY).coerceIn(-travel, 0f)
    }
}
