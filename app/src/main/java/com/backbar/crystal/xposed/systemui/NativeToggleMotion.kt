package com.backbar.crystal.xposed.systemui

import androidx.compose.ui.platform.AndroidUiDispatcher
import com.backbar.crystal.ui.components.liquid.DampedDragAnimation
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.math.abs

/** Same Compose Animatable springs used by LiquidToggle; native input stays native. */
private class ComposeToggleDriver(initial: Boolean) {
    @Volatile var failed = false
        private set
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob() + CoroutineExceptionHandler { _, error ->
        failed = true
        android.util.Log.e("LiquidBarSwitch", "Compose animation failed; using native springs", error)
    })
    val animation = DampedDragAnimation(
        animationScope = scope, initialValue = if (initial) 1f else 0f,
        valueRange = 0f..1f, visibilityThreshold = .001f,
        initialScale = 1f, pressedScale = ToggleSpec.PRESS_SCALE,
        onDragStarted = {}, onDragStopped = {}, onDrag = { _, _ -> }
    )
    private var held = false
    private var requested = if (initial) 1f else 0f
    private var warmUntil = 0L
    private var wasDragging = false

    fun update(checked: Boolean, pressed: Boolean, dragging: Boolean, nativePosition: Float, now: Long, animate: Boolean) {
        val target = if (dragging) nativePosition else if (checked) 1f else 0f
        if (!animate) {
            // Rendering reads native checked state directly when system animations are disabled.
            return
        }
        if (pressed && !held) {
            animation.press()
            warmUntil = now + 100L
        }
        val changed = abs(requested - target) > .0001f
        if (changed) {
            requested = target
            if (pressed || held || wasDragging) animation.updateValue(target)
            else animation.animateToValue(target)
            warmUntil = now + 100L
        }
        if (!pressed && held) {
            animation.release()
            warmUntil = now + 100L
        }
        held = pressed
        wasDragging = dragging
    }
    fun moving(now: Long): Boolean = now < warmUntil ||
        abs(animation.value - requested) > .001f ||
        abs(animation.pressProgress - if (held) 1f else 0f) > .001f ||
        abs(animation.scaleX - if (held) ToggleSpec.PRESS_SCALE else 1f) > .002f ||
        abs(animation.scaleY - if (held) ToggleSpec.PRESS_SCALE else 1f) > .002f
    fun sample() = ToggleSample(animation.value, animation.pressProgress, animation.scaleX, animation.scaleY, animation.velocity)
    fun dispose() { scope.cancel() }
}


// The original driver is used where available. Native fallback avoids loading
// Compose input/frame machinery in a host that bundles incompatible libraries.
internal data class ToggleSample(val value: Float, val pressProgress: Float, val scaleX: Float,
    val scaleY: Float, val velocity: Float)

internal class NativeToggleMotion(initial: Boolean) {
    private var compose: ComposeToggleDriver? = try { ComposeToggleDriver(initial) }
        catch (error: Throwable) {
            android.util.Log.w("LiquidBarSwitch", "Compose driver unavailable; using matched springs", error)
            null
        }
    private val fallback = NativeToggleSpring(initial)
    val optics = NativeToggleOptics()
    fun update(checked: Boolean, pressed: Boolean, dragging: Boolean, nativePosition: Float, now: Long, animate: Boolean) {
        fallback.update(checked, pressed, dragging, nativePosition, now, animate)
        val current = compose ?: return
        try {
            if (current.failed) { current.dispose(); compose = null; return }
            current.update(checked, pressed, dragging, nativePosition, now, animate)
        } catch (error: Throwable) {
            android.util.Log.w("LiquidBarSwitch", "Switch animation fallback", error)
            runCatching { current.dispose() }
            compose = null
        }
    }
    fun sample(): ToggleSample {
        val driver = compose ?: return fallback.sample()
        return try { driver.sample() } catch (_: Throwable) { fallback.sample() }
    }
    fun moving(now: Long): Boolean = runCatching { compose?.moving(now) ?: fallback.moving() }
        .getOrElse { fallback.moving() }
    fun dispose() { runCatching { compose?.dispose() }; compose = null }
}
