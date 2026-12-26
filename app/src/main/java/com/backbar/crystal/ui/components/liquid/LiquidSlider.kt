package com.backbar.crystal.ui.components.liquid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.backbar.crystal.ui.components.LocalControlsEnabled
import io.github.neoruaa.glasmio.glass.render.Backdrop

// Keep the same API as the other liquid controls. The translucent thumb
// composites directly over the track, without capturing a second backdrop.
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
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
    val enabled = valid && LocalControlsEnabled.current
    val bounded = if (value.isFinite()) value.coerceIn(range) else range.start
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val dragging by interactions.collectIsDraggedAsState()
    val amount by animateFloatAsState(
        if (enabled && (pressed || dragging)) 1f else 0f,
        animationSpec = tween(150), label = "Slider glass"
    )
    val colors = MaterialTheme.colorScheme
    Slider(
        value = bounded,
        onValueChange = onValueChange,
        valueRange = range,
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else .42f),
        enabled = enabled,
        interactionSource = interactions,
        onValueChangeFinished = onValueChangeFinished,
        track = { _ ->
            Box(Modifier.fillMaxWidth().height(5.dp)
                .background(colors.onSurface.copy(alpha = .17f), CircleShape)) {
                Box(Modifier.fillMaxWidth(sliderFraction(bounded, range)).height(5.dp)
                    .background(colors.primary, CircleShape))
            }
        },
        thumb = { _ ->
            // Scale only the drawn layer so pressing never moves the end stops.
            Box(Modifier.size(28.dp, 17.dp)
                .graphicsLayer {
                    scaleX = 1f + .18f * amount
                    scaleY = 1f + .18f * amount
                }
                .shadow(2.dp + 2.dp * amount, CircleShape)
                .background(Brush.verticalGradient(listOf(
                    Color.White.copy(alpha = 1f - .36f * amount),
                    Color.White.copy(alpha = 1f - .82f * amount),
                    Color.White.copy(alpha = 1f - .57f * amount)
                )), CircleShape)
                .border(.75.dp, Brush.verticalGradient(listOf(
                    Color.White, Color.Black.copy(alpha = .15f),
                    Color.White.copy(alpha = .83f)
                )), CircleShape))
        }
    )
}
