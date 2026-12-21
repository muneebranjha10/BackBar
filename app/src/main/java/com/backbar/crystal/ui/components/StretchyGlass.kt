package com.backbar.crystal.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import com.backbar.crystal.ui.components.liquid.InteractiveHighlight
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.navigationGlassBackground as ioGlass
import io.github.neoruaa.glasmio.glass.rememberNavigationInnerShadows
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

@androidx.compose.runtime.Composable
fun Modifier.stretchyGlass(
    backdrop: Backdrop,
    shape: Shape,
    tint: Color,
    highlight: InteractiveHighlight,
    blurRadius: Dp = 16.dp
): Modifier = ioGlass(
    backdrop = backdrop, shape = { shape }, containerColor = tint,
    navigationMaterial = true, isDark = LocalGlassColors.current.isDark,
    appearance = LocalGlassAppearance.current,
    innerShadows = rememberNavigationInnerShadows(LocalGlassAppearance.current.usesRefraction),
    material = NavigationGlassMaterial.RegularMedium, blurRadius = blurRadius,
    layerBlock = {
        if (size.minDimension <= 0f) return@ioGlass
        val width = size.width
        val height = size.height
        val reach = size.minDimension
        val grow = lerp(1f, 1f + PRESS_GROW.toPx() / reach, highlight.pressProgress)
        val offset = highlight.offset
        translationX = reach * tanh(PULL * offset.x / reach)
        translationY = reach * tanh(PULL * offset.y / reach)
        val stretch = DRAG_STRETCH.toPx() / reach
        val angle = atan2(offset.y, offset.x)
        scaleX = grow + stretch * abs(cos(angle) * offset.x / size.maxDimension) * (width / height).fastCoerceAtMost(1f)
        scaleY = grow + stretch * abs(sin(angle) * offset.y / size.maxDimension) * (height / width).fastCoerceAtMost(1f)
    },
)
    .then(highlight.modifier)
    .then(highlight.gestureModifier)

private val PRESS_GROW = 6.dp
private val DRAG_STRETCH = 12.dp
private const val PULL = 0.05f
