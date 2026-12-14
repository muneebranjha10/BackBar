package com.backbar.crystal.xposed.navbar

/** Geometry of a translated full-screen sheet; all values are physical pixels. */
internal object SwipeSheetGeometry {
    fun bottom(pillBottom: Float, height: Float, density: Float): Float {
        if (!pillBottom.isFinite() || !height.isFinite() || !density.isFinite() ||
            height <= 0f || density <= 0f) return 0f
        return (pillBottom + 10f * density).coerceIn(0f, height)
    }

    fun radius(width: Float, height: Float, density: Float, nativeRadius: Float): Float {
        if (!width.isFinite() || !height.isFinite() || !density.isFinite() ||
            width <= 0f || height <= 0f || density <= 0f) return 0f
        val native = nativeRadius.takeIf { it.isFinite() && it > 0f } ?: 0f
        return maxOf(42f * density, native).coerceAtMost(minOf(width, height) / 2f)
    }
}
