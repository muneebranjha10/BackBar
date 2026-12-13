package com.backbar.crystal.xposed.systemui

internal object NotificationMaterial {
    // Default at 55% is moderate smoke, endpoints leave useful contrast.
    fun tint(dark: Boolean, amount: Float): Int {
        val f = if (amount.isFinite()) amount.coerceIn(0f,1f) else .55f
        val alpha = ((.16f+.76f*f)*255f+.5f).toInt().coerceIn(0,255)
        val rgb = if (dark) 0x17191D else 0xE6E8ED
        return (alpha shl 24) or rgb
    }
}
