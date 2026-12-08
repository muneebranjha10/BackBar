package com.backbar.crystal.xposed.systemui

internal data class ToggleSample(val value: Float, val pressProgress: Float, val scaleX: Float,
    val scaleY: Float, val velocity: Float)

/**
 * Native host rendering uses a single synchronous spring state machine.
 * Keep the same ToggleSpec constants as LiquidToggle, but never launch
 * Compose press/release jobs from a foreign View's draw callback.
 * The original Settings Compose overlay still uses LiquidToggle directly.
 */
internal class NativeToggleMotion(initial: Boolean) {
    private val spring = NativeToggleSpring(initial)
    val optics = NativeToggleOptics()
    fun update(checked: Boolean, pressed: Boolean, dragging: Boolean, nativePosition: Float, now: Long, animate: Boolean) {
        spring.update(checked, pressed, dragging, nativePosition, now, animate)
    }
    fun sample(): ToggleSample = spring.sample()
    fun moving(now: Long): Boolean = spring.moving()
    fun dispose() = Unit
}
