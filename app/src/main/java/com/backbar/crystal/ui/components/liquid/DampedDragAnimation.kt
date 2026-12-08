package com.backbar.crystal.ui.components.liquid

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    initialValue: Float,
    private val valueRange: ClosedRange<Float>,
    visibilityThreshold: Float,
    private val initialScale: Float,
    private val pressedScale: Float,
    private val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit,
    private val onDragStopped: DampedDragAnimation.() -> Unit,
    private val onDragCancelled: (DampedDragAnimation.() -> Unit)? = null,
    private val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit
) {

    private val valueSpec = spring(ToggleSpec.VALUE_DAMPING, ToggleSpec.VALUE_STIFFNESS, visibilityThreshold)
    private val velocitySpec = spring(ToggleSpec.VELOCITY_DAMPING, ToggleSpec.VELOCITY_STIFFNESS, visibilityThreshold * 10f)
    private val pressSpec = spring(ToggleSpec.PRESS_DAMPING, ToggleSpec.PRESS_STIFFNESS, 0.001f)
    private val scaleXSpec = spring(ToggleSpec.X_DAMPING, ToggleSpec.SCALE_STIFFNESS, 0.001f)
    private val scaleYSpec = spring(ToggleSpec.Y_DAMPING, ToggleSpec.SCALE_STIFFNESS, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)
    private val velocityTracker = VelocityTracker()
    private var pressJob: Job? = null
    private var releaseJob: Job? = null
    private var valueJob: Job? = null
    private var velocityJob: Job? = null

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = valueAnimation.targetValue
    val progress: Float get() = (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
    val pressProgress: Float get() = pressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        inspectDragGestures(
            onDragStart = { down ->
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                onDragStopped()
                release()
            },
            onDragCancel = {
                if (onDragCancelled != null) onDragCancelled.invoke(this@DampedDragAnimation) else onDragStopped()
                release()
            },
            consumeUp = onDragCancelled != null
        ) { _, dragAmount -> onDrag(size, dragAmount) }
    }

    fun press() {
        velocityTracker.resetTracking()
        releaseJob?.cancel()
        pressJob?.cancel()
        pressJob = animationScope.launch {
            launch { pressAnimation.animateTo(1f, pressSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYSpec) }
        }
    }

    fun release() {
        // A newer press cancels this release; a canceled travel cannot keep
        // the glass thumb expanded forever.
        releaseJob?.cancel()
        releaseJob = animationScope.launch {
            withFrameNanos { }
            val threshold = ((valueRange.endInclusive-valueRange.start)*.025f).coerceAtLeast(.0001f)
            withTimeoutOrNull(280L) {
                snapshotFlow { abs(valueAnimation.value-valueAnimation.targetValue) }
                    .filter { it < threshold }.first()
            }
            // Let the expansion finish while the value is travelling.
            // Cancel only when it is actually time to contract.
            pressJob?.cancel()
            launch { pressAnimation.animateTo(0f, pressSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYSpec) }
        }
    }

    fun updateValue(value: Float) {
        if (!value.isFinite()) return
        val target = value.coerceIn(valueRange)
        valueJob?.cancel()
        valueJob = animationScope.launch {
            valueAnimation.animateTo(target, valueSpec) { updateVelocity() }
        }
    }

    fun animateToValue(value: Float) {
        if (!value.isFinite()) return
        press()
        val target = value.coerceIn(valueRange)
        valueJob?.cancel()
        valueJob = animationScope.launch { valueAnimation.animateTo(target, valueSpec) }
        velocityJob?.cancel()
        velocityJob = animationScope.launch { velocityAnimation.animateTo(0f, velocitySpec) }
        release()
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(SystemClock.uptimeMillis(), Offset(value, 0f))
        val range = valueRange.endInclusive-valueRange.start
        if (range <= 0f || !range.isFinite()) return
        val target = velocityTracker.calculateVelocity().x / range
        if (!target.isFinite()) return
        velocityJob?.cancel()
        velocityJob = animationScope.launch { velocityAnimation.animateTo(target, velocitySpec) }
    }
}
