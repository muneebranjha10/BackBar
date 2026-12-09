package com.backbar.crystal.ui.components.liquid

internal object SliderMotion {
    fun fraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
        val span = range.endInclusive - range.start
        if (!span.isFinite() || span <= 0f || !value.isFinite()) return 0f
        return ((value - range.start) / span).coerceIn(0f, 1f)
    }

    fun valueAt(x: Float, width: Float, inset: Float, range: ClosedFloatingPointRange<Float>, isLtr: Boolean): Float {
        val travel = width - 2f * inset
        if (!travel.isFinite() || travel <= 0f || !x.isFinite()) return range.start
        val position = ((x - inset) / travel).coerceIn(0f, 1f)
        val f = if (isLtr) position else 1f - position
        return (range.start + (range.endInclusive - range.start) * f).coerceIn(range)
    }
}
