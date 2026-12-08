package com.backbar.crystal.ui.components.liquid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.backbar.crystal.ui.theme.ToggleOn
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

internal val LocalToggleSingleTap = staticCompositionLocalOf { true }

@Composable
fun LiquidToggle(
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val dragWidth = with(density) { ToggleSpec.TRAVEL.dp.toPx() }
    val animationScope = rememberCoroutineScope()
    val singleTap by rememberUpdatedState(LocalToggleSingleTap.current)
    val touchSlop by rememberUpdatedState(LocalViewConfiguration.current.touchSlop)
    var travel by remember { mutableFloatStateOf(0f) }
    var didDrag by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (selected) 1f else 0f) }
    val animation = remember(animationScope) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = fraction,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = ToggleSpec.PRESS_SCALE,
            onDragStarted = { didDrag = false; travel = 0f },
            onDragStopped = {
                if (didDrag) {
                    fraction = if ((if (singleTap) fraction else targetValue) >= 0.5f) 1f else 0f
                    didDrag = false
                } else {
                    fraction = if (currentSelected) 0f else 1f
                }
                currentOnSelect(fraction == 1f)
            },
            onDragCancelled = {
                didDrag = false
                travel = 0f
                fraction = if (currentSelected) 1f else 0f
            },
            onDrag = drag@{ _, dragAmount ->
                var dx = dragAmount.x
                if (singleTap && !didDrag) {
                    travel += dx
                    if (abs(travel) <= touchSlop) return@drag
                    didDrag = true
                    // Ignore tap jitter, but retain movement beyond the threshold.
                    dx = travel - if (travel > 0f) touchSlop else -touchSlop
                } else if (!didDrag) didDrag = dx != 0f
                val delta = dx / dragWidth
                fraction = (if (isLtr) fraction + delta else fraction - delta).fastCoerceIn(0f, 1f)
            }
        )
    }
    LaunchedEffect(animation) {
        snapshotFlow { fraction }.collectLatest { animation.updateValue(it) }
    }
    LaunchedEffect(selected) {
        val target = if (selected) 1f else 0f
        if (target != fraction) {
            fraction = target
            animation.animateToValue(target)
        }
    }

    val trackBackdrop = rememberLayerBackdrop()
    val glassTint = LocalGlassTint.current
    val trackColor = ToggleTrack.let { it.copy(alpha = GlobalGlassTint.opacity(it.alpha,glassTint)) }
    val onColor = ToggleOn
    val refracting by remember(animation) { derivedStateOf { animation.pressProgress > ToggleSpec.VISIBLE_PRESS } }
    val combined = rememberCombinedBackdrop(backdrop, rememberBackdrop(trackBackdrop) { drawBackdrop ->
        val progress = animation.pressProgress
        scale(lerp(ToggleSpec.TRACK_SCALE_X_START, ToggleSpec.TRACK_SCALE_END, progress), lerp(0f, ToggleSpec.TRACK_SCALE_END, progress)) { drawBackdrop() }
    })

    Box(modifier.size(ToggleSpec.TRACK_W.dp, ToggleSpec.TRACK_H.dp).semantics {
        role = Role.Switch
        toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
        stateDescription = if (selected) "on" else "off"
        onClick { currentOnSelect(!currentSelected); true }
    }.then(animation.modifier), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .layerBackdrop(trackBackdrop)
                .clip(Capsule())
                .drawBehind { drawRect(lerp(trackColor, onColor, animation.value)) }
                .size(ToggleSpec.TRACK_W.dp, ToggleSpec.TRACK_H.dp)
        )
        Box(
            Modifier
                .graphicsLayer {
                    val padding = ToggleSpec.PADDING.dp.toPx()
                    translationX = if (isLtr) lerp(padding, padding + dragWidth, animation.value)
                    else lerp(-padding, -(padding + dragWidth), animation.value)
                }
                .graphicsLayer {
                    val velocity = animation.velocity / ToggleSpec.VELOCITY_DIVISOR
                    scaleX = animation.scaleX / (1f - (velocity * ToggleSpec.VELOCITY_X).fastCoerceIn(-ToggleSpec.MAX_STRETCH, ToggleSpec.MAX_STRETCH))
                    scaleY = animation.scaleY * (1f - (velocity * ToggleSpec.VELOCITY_Y).fastCoerceIn(-ToggleSpec.MAX_STRETCH, ToggleSpec.MAX_STRETCH))
                }
                .then(if (refracting) Modifier.drawBackdrop(
                    backdrop = combined,
                    shape = { Capsule() },
                    effects = {
                        val progress = animation.pressProgress
                        lens(ToggleSpec.LENS_HEIGHT.dp.toPx() * progress, ToggleSpec.LENS_AMOUNT.dp.toPx() * progress, chromaticAberration = true)
                    },
                    highlight = { Highlight.Ambient.copy(alpha = animation.pressProgress) },
                    onDrawSurface = { drawRect(Color.White.copy(alpha = GlobalGlassTint.opacity(1f - animation.pressProgress,glassTint))) }
                ) else Modifier.clip(Capsule()).drawBehind { drawRect(Color.White) })
                .size(ToggleSpec.THUMB_W.dp, ToggleSpec.THUMB_H.dp)
        )
    }
}
