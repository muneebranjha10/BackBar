package com.backbar.crystal.xposed.systemui

import kotlin.math.abs

/** Choose one interval per gesture. Reversing within it never skips a layout. */
internal object CountPolicy {
    enum class Mode { COUNT, STACK, LIST }
    enum class Path { COUNT_STACK, STACK_LIST, PLATFORM }

    fun path(start: Mode, dy: Float, hasStack: Boolean, scrolled: Boolean): Path {
        if (!dy.isFinite() || dy == 0f || scrolled) return Path.PLATFORM
        return when (start) {
            Mode.COUNT -> if (dy < 0f) Path.COUNT_STACK else Path.PLATFORM
            Mode.STACK -> if (dy > 0f) Path.COUNT_STACK else if (hasStack) Path.STACK_LIST else Path.PLATFORM
            Mode.LIST -> if (dy > 0f && hasStack) Path.STACK_LIST else Path.PLATFORM
        }
    }

    fun label(n: Int) = when {
        n <= 0 -> ""
        n == 1 -> "1 Notification"
        else -> "$n Notifications"
    }

    fun contribution(attachedChildren: Int) = maxOf(1, attachedChildren)
    fun center(height: Int, density: Float, inset: Int, sensorTop: Int?): Float? {
        if (height <= 0 || density <= 0f || !density.isFinite() || inset < 0) return null
        val low = height - maxOf(70f * density, height * .078f, inset + 36f * density)
        val y = if (sensorTop != null && sensorTop in (height/2+1)..height)
            minOf(low, sensorTop - 40f * density) else low
        return y.takeIf { it > .38f * height && it + 24f * density < height - inset }
    }

    fun blend(x: Float): Float {
        val t = x.coerceIn(0f,1f)
        return t * t * (3f - 2f * t)
    }
    fun labelAlpha(fold: Float) = blend((fold - .46f) / .54f)
    fun cardAlpha(fold: Float) = 1f - blend((fold - .16f) / .71f)
    fun cardScale(fold: Float) = 1f - .63f * blend(fold)
    fun pinch(start: Float, current: Float): Float =
        if (start.isFinite() && current.isFinite() && start > 0f && current >= 0f)
            (start - current) * 1.35f else 0f
}

/** Reuse the list's density-scaled velocity filter in the lower interval. */
internal class CountPull(initialFold: Float, density: Float, private val slop: Float, down: Long) {
    private val initial = initialFold
    private val pull = StackPull(1f - initialFold, density, slop, 105f * density, down)
    private var travelled = false
    fun move(dx: Float, dy: Float, time: Long): Float {
        if (abs(dx) > slop || abs(dy) > slop) travelled = true
        return 1f - pull.move(dx,dy,time)
    }
    fun finish(cancel: Boolean, tap: Boolean): Boolean =
        if (cancel) initial >= .5f else if (tap && !travelled) false else !pull.finish(false,false)
}
