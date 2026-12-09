package com.backbar.crystal.ui.components.liquid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.ui.theme.LocalGlassTint
import com.backbar.crystal.ui.theme.ToggleOn
import com.backbar.crystal.ui.theme.ToggleTrack
import com.kyant.backdrop.Backdrop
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
    val tint = LocalGlassTint.current
    val activeColor = ToggleOn
    val trackColor = ToggleTrack.let { it.copy(alpha = GlobalGlassTint.opacity(it.alpha, tint)) }
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(dampingRatio = .8f, stiffness = 650f),
        label = "sliderPress"
    )
    val fraction = SliderMotion.fraction(value, valueRange)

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
            .pointerInput(valueRange, isLtr) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed) return@awaitEachGesture
                    val inset = 20.dp.toPx()
                    val slop = viewConfiguration.touchSlop
                    val start = down.position
                    var dragging = false
                    var changed = false
                    pressed = true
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
                        pressed = false
                        if (changed) currentOnFinished?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(6.dp)
            .clip(Capsule()).background(trackColor), contentAlignment = Alignment.CenterStart) {
            if (fraction > 0f) {
                Box(Modifier.fillMaxWidth(fraction).height(6.dp).clip(Capsule()).background(activeColor))
            }
        }
        Box(
            Modifier.graphicsLayer {
                val travel = (widthPx - size.width).coerceAtLeast(0f)
                translationX = travel * fraction * if (isLtr) 1f else -1f
                val p = press.coerceIn(0f, 1f)
                scaleX = 1f + .16f * p
                scaleY = 1f + .12f * p
            }.then(
                if (press > .001f) Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = { lens(6.dp.toPx() * press.coerceIn(0f,1f), 8.dp.toPx() * press.coerceIn(0f,1f), chromaticAberration = true) },
                    highlight = { Highlight.Ambient.copy(alpha = press.coerceIn(0f,1f)) },
                    // Keep a readable white thumb instead of disappearing into the backdrop.
                    onDrawSurface = { drawRect(Color.White.copy(alpha = GlobalGlassTint.opacity(1f - .38f * press.coerceIn(0f,1f), tint))) }
                ) else Modifier.clip(Capsule()).background(Color.White)
            ).size(40.dp, 24.dp)
        )
    }
}
