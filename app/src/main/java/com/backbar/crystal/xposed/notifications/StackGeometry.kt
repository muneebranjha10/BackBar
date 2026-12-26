package com.backbar.crystal.xposed.notifications

/** Positions in the host's coordinate space. The first entry stays in front. */
internal object StackGeometry {
    const val MAX_CARDS = 5
    const val REAR_LAYERS = 2
    const val STEP_DP = 16f

    fun inset(index: Int, width: Int, open: Float): Int =
        (width.coerceAtLeast(0) * .032f * depth(index) * (1f - unit(open))).toInt()
    const val GAP_DP = 8f

    fun depth(index: Int) = index.coerceIn(0, REAR_LAYERS)
    // Also used by the in-app preview. Depth changes the exposed height,
    // never the density, width or text size of an older notification.
    @Suppress("UNUSED_PARAMETER")
    fun scale(index: Int, open: Float) = 1f

    fun top(index: Int, firstHeight: Float, height: Float, anchor: Float,
            nativeTop: Float, density: Float, open: Float): Float {
        if (!nativeTop.isFinite()) return 0f
        if (!anchor.isFinite() || !density.isFinite() || density <= 0f ||
            !height.isFinite() || height <= 0f || !firstHeight.isFinite() || firstHeight <= 0f)
            return nativeTop
        if (unit(open) >= 1f) return nativeTop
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

    data class Slot(val top: Float, val bottom: Float, val foldable: Boolean)

    // In top-to-bottom order, choose one contiguous run. Never cross an
    // ineligible row, a visual section gap, or an overlapping notification.
    fun stableRun(slots: List<Slot>, density: Float): IntRange {
        if (!density.isFinite() || density <= 0f || slots.size < 2) return IntRange.EMPTY
        var first = 0
        var best = IntRange.EMPTY
        var length = 1
        var furthest = Float.NEGATIVE_INFINITY
        for ((i, slot) in slots.withIndex()) {
            if (!slot.top.isFinite() || !slot.bottom.isFinite() || slot.bottom < slot.top)
                return IntRange.EMPTY
            if (i > 0) {
                if (slot.top < slots[i-1].top) return IntRange.EMPTY
                if (slot.top - slots[i-1].bottom > 24f * density) first = i
            }
            // One UI can pile clipped rows into the shelf. Exclude both sides
            // of an overlap, including every row covered by a taller one.
            val overlaps = slot.top < furthest - 1f ||
                (i < slots.lastIndex && slots[i+1].top < slot.bottom - 1f)
            furthest = maxOf(furthest, slot.bottom)
            if (!slot.foldable || overlaps || slot.top == slot.bottom) first = i + 1
            val size = i + 1 - first
            if (size > length && size <= 12) {
                best = first..i
                length = size
            }
        }
        return best
    }

    private fun unit(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 1f
}
