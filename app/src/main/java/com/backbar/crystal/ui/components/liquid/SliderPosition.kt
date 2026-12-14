package com.backbar.crystal.ui.components.liquid

/** Stationary track coordinates shared by rendering and touch input. */
internal fun sliderFraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span > 0f && span.isFinite() && value.isFinite())
        ((value - range.start) / span).coerceIn(0f, 1f) else 0f
}

internal fun sliderCenter(fraction: Float, width: Float, inset: Float, isLtr: Boolean): Float {
    val progress = if (isLtr) fraction else 1f - fraction
    return inset + (width - 2f * inset).coerceAtLeast(0f) * progress.coerceIn(0f, 1f)
}

internal fun sliderValueAt(x: Float, width: Float, inset: Float, isLtr: Boolean,
    range: ClosedFloatingPointRange<Float>): Float {
    val travel = width - 2f * inset
    if (travel <= 0f || !travel.isFinite() || !x.isFinite()) return range.start
    val raw = ((x - inset) / travel).coerceIn(0f, 1f)
    val fraction = if (isLtr) raw else 1f - raw
    return range.start + (range.endInclusive - range.start) * fraction
}
