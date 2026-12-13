package com.backbar.crystal.ui.components.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.util.lerp
import androidx.compose.ui.util.fastCoerceIn
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.backbar.crystal.ui.theme.ToggleOn
import com.backbar.crystal.ui.theme.ToggleTrack
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.shapes.Capsule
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
    val activeColor = ToggleOn
    val trackColor = ToggleTrack
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    val scope = rememberCoroutineScope()
    val currentValue by rememberUpdatedState(value)
    val animation = remember(scope, valueRange) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = currentValue.coerceIn(valueRange),
            valueRange = valueRange,
            visibilityThreshold = ((valueRange.endInclusive-valueRange.start)/1000f).coerceAtLeast(.0001f),
            initialScale = 1f,
            pressedScale = 1.5f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> }
        )
    }
    val fraction = SliderMotion.fraction(value, valueRange)
    val trackBackdrop = rememberLayerBackdrop()
    // Original GlassLayer optics and springs; position is independent of animation jobs.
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
            if (animation.targetValue != target) animation.updateValue(target)
        }
    }

    // One stationary full-width touch target. The value is never spring-animated:
    // the thumb, track and preview all use the same draft value during dragging.
    BoxWithConstraints(
        modifier.fillMaxWidth().height(44.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange)
                setProgress { next ->
                    currentOnChange(next.coerceIn(valueRange))
                    currentOnFinished?.invoke()
                    true
                }
            }
            .pointerInput(animation, valueRange, isLtr) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed) return@awaitEachGesture
                    val inset = 20.dp.toPx()
                    val slop = viewConfiguration.touchSlop
                    val start = down.position
                    var dragging = false
                    var changed = false
                    animation.press()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) {
                                // Tap anywhere on the track, or finish at the final finger position.
                                val dx = abs(change.position.x - start.x)
                                val dy = abs(change.position.y - start.y)
                                if (dragging || (dx <= slop && dy <= slop)) {
                                    currentOnChange(SliderMotion.valueAt(change.position.x, size.width.toFloat(), inset, valueRange, isLtr))
                                    changed = true
                                    change.consume()
                                }
                                break
                            }
                            if (!dragging) {
                                val dx = abs(change.position.x - start.x)
                                val dy = abs(change.position.y - start.y)
                                if (dy > slop && dy > dx) break // let the page scroll vertically
                                if (dx <= slop || dx < dy) continue
                                dragging = true
                            }
                            currentOnChange(SliderMotion.valueAt(change.position.x, size.width.toFloat(), inset, valueRange, isLtr))
                            changed = true
                            change.consume()
                        }
                    } finally {
                        animation.release()
                        if (changed) currentOnFinished?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        Box(Modifier.layerBackdrop(trackBackdrop).fillMaxWidth().padding(horizontal = 20.dp).height(6.dp)
            .clip(Capsule()).background(trackColor), contentAlignment = Alignment.CenterStart) {
            if (fraction > 0f) {
                Box(Modifier.fillMaxWidth(fraction).height(6.dp).clip(Capsule()).background(activeColor))
            }
        }
        Box(
            Modifier.graphicsLayer {
                val travel = (widthPx - size.width).coerceAtLeast(0f)
                translationX = travel * fraction * if (isLtr) 1f else -1f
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
                    onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - animation.pressProgress)) }
                )
                .size(40.dp, 24.dp)
        )
    }
}
