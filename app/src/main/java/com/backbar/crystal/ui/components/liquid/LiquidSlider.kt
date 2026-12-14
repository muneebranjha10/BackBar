package com.backbar.crystal.ui.components.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.backbar.crystal.ui.theme.Accent
import com.backbar.crystal.ui.theme.ToggleTrack
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.ui.theme.LocalGlassTint
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val glassTint = LocalGlassTint.current
    val accentColor = Accent
    val trackColor = ToggleTrack.let { it.copy(alpha = GlobalGlassTint.opacity(it.alpha,glassTint)) }
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    val trackBackdrop = rememberLayerBackdrop()
    val threshold = (valueRange.endInclusive - valueRange.start) / 1000f

    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
        val trackWidth = constraints.maxWidth.toFloat()
        val inset = with(LocalDensity.current) { 10.dp.toPx() }.coerceAtMost(trackWidth / 2f)
        val thumbWidth = with(LocalDensity.current) { 40.dp.toPx() }
        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        var dragging by remember(valueRange) { mutableStateOf(false) }
        var fingerValue by remember(valueRange) { mutableFloatStateOf(currentValue.coerceIn(valueRange)) }
        var tapAnimating by remember(valueRange) { mutableStateOf(false) }
        val animation = remember(animationScope, valueRange) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = currentValue.coerceIn(valueRange),
                valueRange = valueRange,
                visibilityThreshold = threshold.coerceAtLeast(0.0001f),
                initialScale = 1f,
                pressedScale = 1.5f,
                onDragStarted = {},
                onDragStopped = {},
                onDrag = { _, _ -> }
            )
        }
        // While dragging, the visible position is the actual finger value, not
        // an asynchronous spring target. Spring travel is retained for taps.
        val visualProgress = {
            if (tapAnimating && !dragging) animation.progress.fastCoerceIn(0f, 1f)
            else sliderFraction(if (dragging) fingerValue else currentValue, valueRange)
        }
        val pressed by remember(animation) { derivedStateOf { animation.pressProgress > 0f } }
        val thumbBackdrop = rememberCombinedBackdrop(
            backdrop,
            rememberBackdrop(trackBackdrop) { drawBackdrop ->
                val progress = animation.pressProgress
                scale(lerp(2f / 3f, 1f, progress), lerp(0f, 1f, progress)) { drawBackdrop() }
            }
        )
        LaunchedEffect(animation) {
            snapshotFlow { currentValue }.collectLatest { target ->
                if (!dragging && animation.targetValue != target) animation.updateValue(target)
            }
        }

        // Stable full-size hit area: a moving/scaled thumb must never own
        // pointer coordinates. Vertical scrolling is still allowed before
        // horizontal touch slop is crossed.
        Box(
            Modifier.fillMaxWidth().height(48.dp)
                .pointerInput(animation, valueRange, trackWidth, inset, isLtr) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (trackWidth <= 2f * inset || valueRange.endInclusive <= valueRange.start) return@awaitEachGesture
                        val center = sliderCenter(visualProgress(), trackWidth, inset, isLtr)
                        val grabbedThumb = abs(down.position.x - center) <= thumbWidth / 2f
                        val grabOffset = if (grabbedThumb) down.position.x - center else 0f
                        val initialValue = if (tapAnimating) {
                            valueRange.start + visualProgress() * (valueRange.endInclusive - valueRange.start)
                        } else currentValue
                        fingerValue = initialValue.coerceIn(valueRange)
                        tapAnimating = false
                        animation.press()
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                if (!change.pressed) {
                                    if (dragging) {
                                        change.consume()
                                    } else if (abs(change.position.y - down.position.y) < viewConfiguration.touchSlop) {
                                        change.consume()
                                        if (!grabbedThumb) {
                                            val next = sliderValueAt(change.position.x, trackWidth, inset, isLtr, valueRange)
                                            fingerValue = next
                                            tapAnimating = true
                                            animation.animateToValue(next)
                                            currentOnChange(next)
                                            currentOnFinished?.invoke()
                                        }
                                    }
                                    break
                                }
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (!dragging) {
                                    if (abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) break
                                    if (abs(dx) <= viewConfiguration.touchSlop) continue
                                    dragging = true
                                }
                                change.consume()
                                val next = sliderValueAt(change.position.x - grabOffset, trackWidth, inset, isLtr, valueRange)
                                fingerValue = next
                                animation.updateValue(next)
                                currentOnChange(next)
                            }
                        } finally {
                            if (dragging) {
                                currentOnChange(fingerValue)
                                currentOnFinished?.invoke()
                            }
                            dragging = false
                            animation.release()
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
        Box(Modifier.layerBackdrop(trackBackdrop)) {
            Box(
                Modifier
                    .clip(Capsule())
                    .background(trackColor)
                    .height(6.dp)
                    .fillMaxWidth()
            )
            Box(
                Modifier
                    .clip(Capsule())
                    .background(accentColor)
                    .height(6.dp)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val width = (constraints.maxWidth * visualProgress()).fastRoundToInt()
                        layout(width, placeable.height) { placeable.place(0, 0) }
                    }
            )
        }

        Box(
            Modifier
                .graphicsLayer {
                    val center = sliderCenter(visualProgress(), trackWidth, inset, isLtr)
                    translationX = if (isLtr) center - size.width / 2f
                        else center - trackWidth + size.width / 2f
                }
                .drawBackdrop(
                    backdrop = if (pressed) thumbBackdrop else backdrop,
                    shape = { Capsule() },
                    effects = {
                        val progress = animation.pressProgress
                        if (progress > 0f) {
                            blur(8.dp.toPx() * (1f - progress))
                            lens(10.dp.toPx() * progress, 14.dp.toPx() * progress, chromaticAberration = true)
                        }
                    },
                    highlight = {
                        val progress = animation.pressProgress
                        if (progress > 0f) {
                            Highlight.Ambient.copy(
                                width = Highlight.Ambient.width / 1.5f,
                                blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                                alpha = progress
                            )
                        } else {
                            null
                        }
                    },
                    shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.05f)) },
                    innerShadow = {
                        val progress = animation.pressProgress
                        if (progress > 0f) InnerShadow(radius = 4.dp * progress, alpha = progress) else null
                    },
                    layerBlock = {
                        val velocity = animation.velocity / 10f
                        scaleX = animation.scaleX / (1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f))
                        scaleY = animation.scaleY * (1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f))
                    },
                    onDrawSurface = { drawRect(Color.White.copy(alpha = GlobalGlassTint.opacity(1f - animation.pressProgress,glassTint))) }
                )
                .size(40.dp, 24.dp)
        )
    }
}
