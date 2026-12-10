package com.backbar.crystal.xposed.glass

/** Fail closed before constructing a GPU recording with invalid host geometry. */
internal object RenderGeometry {
    fun valid(width: Float, height: Float, alpha: Float, radii: FloatArray): Boolean =
        width.isFinite() && height.isFinite() && alpha.isFinite() &&
            width > 0f && height > 0f && alpha > 0f &&
            radii.size == 4 && radii.all { it.isFinite() }

    fun validNode(width: Int, height: Int): Boolean =
        width in 1..8192 && height in 1..8192 &&
            width.toLong() * height <= 16_777_216L
}
