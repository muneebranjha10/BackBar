package com.backbar.crystal.xposed.notifications

/** Positions in the host's coordinate space. The first entry stays in front. */
internal object StackGeometry {
    const val MAX_CARDS = 5
    const val REAR_LAYERS = 2
    const val STEP_DP = 7f
    const val GAP_DP = 8f

    fun depth(index: Int) = index.coerceIn(0, REAR_LAYERS)
    fun scale(index: Int, open: Float) = 1f - .054f * depth(index) * (1f - unit(open))

    fun top(index: Int, firstHeight: Float, height: Float, anchor: Float,
            nativeTop: Float, density: Float, open: Float): Float {
        if (!nativeTop.isFinite()) return 0f
        if (!anchor.isFinite() || !density.isFinite() || density <= 0f ||
            !height.isFinite() || height <= 0f || !firstHeight.isFinite() || firstHeight <= 0f)
            return nativeTop
        val folded = anchor + firstHeight - height + depth(index) * STEP_DP * density
        return folded + (nativeTop - folded) * unit(open)
    }

    /** Clip the older rows to the reveal below the previous row. */
    fun reveal(index: Int, top: Float, previousBottom: Float, height: Int): Int {
        if (index == 0 || height <= 0 || !top.isFinite() || !previousBottom.isFinite()) return 0
        return kotlin.math.ceil(previousBottom - top).toInt().coerceIn(0, height)
    }

    fun capacity(space: Float, cardHeight: Float, density: Float): Int {
        if (!space.isFinite() || !cardHeight.isFinite() || !density.isFinite() ||
            density <= 0f || cardHeight <= 0f || space < cardHeight) return 0
        return ((space + GAP_DP * density) / (cardHeight + GAP_DP * density))
            .toInt().coerceIn(0, MAX_CARDS)
    }

    private fun unit(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 1f
}
