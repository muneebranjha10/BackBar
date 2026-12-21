package com.backbar.crystal.ui.components.liquid

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import com.backbar.crystal.ui.components.LocalControlsEnabled

@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val valid = valueRange.start.isFinite() && valueRange.endInclusive.isFinite() &&
        valueRange.endInclusive > valueRange.start
    val range = if (valid) valueRange else 0f..1f
    GlasmioSlider(
        value = if (value.isFinite()) value.coerceIn(range) else range.start,
        onValueChange = onValueChange, valueRange = range, backdrop = backdrop,
        modifier = modifier.fillMaxWidth(), enabled = valid && LocalControlsEnabled.current,
        onValueChangeFinished = onValueChangeFinished
    )
}
