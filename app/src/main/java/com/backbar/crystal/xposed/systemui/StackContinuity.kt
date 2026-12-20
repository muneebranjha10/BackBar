package com.backbar.crystal.xposed.systemui

/** Keep Samsung's overflow icons below the cards in the same host coordinates. */
internal object StackContinuity {
    fun reserve(last: Float, shelfTop: Float, height: Int, density: Float): Int {
        if (!last.isFinite() || !shelfTop.isFinite() || !density.isFinite() ||
            density <= 0f || height <= 0 || shelfTop < last - density) return 0
        return kotlin.math.ceil(maxOf(5f * density, shelfTop - last) + height).toInt()
    }

    fun shift(bottom: Float, top: Float, height: Int, limit: Float, density: Float): Float {
        if (!bottom.isFinite() || !top.isFinite() || !limit.isFinite() ||
            !density.isFinite() || density <= 0f || height <= 0) return 0f
        return (bottom + density * 5f - top).coerceIn(0f, (limit - height - top).coerceAtLeast(0f))
    }

    fun radius(width: Int, height: Int, corners: FloatArray?, fallback: Float): Float {
        val max = minOf(width, height) * .5f
        if (max <= 0f) return 0f
        val r = corners?.firstOrNull()
        return if (r != null && r.isFinite() && r > 0f) minOf(max, r) else minOf(max, fallback)
    }

    fun animate(previous: Int, current: Int, retained: Boolean, idle: Boolean) =
        idle && current >= 2 && (previous == 0 || (retained && current != previous))
}

/** Layout intent is separate from the presence of notification glass. */
internal object StackPresentation {
    const val OPEN_ON_WAKE = true
    fun fraction(expanded: Boolean) = if (expanded) 1f else 0f
    fun independent(child: Boolean, summary: Boolean, expandedGroup: Boolean) =
        !child && !summary && !expandedGroup
}
