package com.backbar.crystal.xposed.systemui

import kotlin.math.abs

/** Only the middle band is a notification gesture surface. Bottom swipes,
 * clock/status bar gestures, taps and invalid geometry stay with One UI. */
internal object LockscreenGesturePolicy {
    enum class Route { STOCK, CANCEL, NOTIFICATIONS, COLLAPSE }

    fun bottom(y: Float, height: Float, density: Float): Boolean =
        !y.isFinite() || !height.isFinite() || height <= 0f || !density.isFinite() ||
            density <= 0f || height - y <= maxOf(80f * density, .16f * height)

    fun middle(y: Float, height: Float, density: Float): Boolean =
        !bottom(y, height, density) && y >= height * .27f && y < height * .76f

    fun route(startY: Float, height: Float, dx: Float, dy: Float,
        density: Float, touchSlop: Float): Route {
        if (!middle(startY, height, density) || !dx.isFinite() || !dy.isFinite() ||
            !touchSlop.isFinite() || touchSlop < 0f || maxOf(abs(dx), abs(dy)) <= touchSlop)
            return Route.STOCK
        if (abs(dy) < maxOf(40f * density, touchSlop) || abs(dy) <= abs(dx)) return Route.CANCEL
        return if (dy < 0f) Route.NOTIFICATIONS else Route.COLLAPSE
    }
}

/** A single drag. No retained MotionEvents or access to row contents. */
internal class StackPull(
    private val initial: Float,
    private val density: Float,
    private val slop: Float,
    available: Float,
    downTime: Long = -1L,
    private val openDownward: Boolean = false
) {
    private val travel = if (density.isFinite() && density > 0f && slop.isFinite() && slop >= 0f &&
        available.isFinite()) available.coerceIn(94f * density, 172f * density) else 0f
    private var lastTime = downTime
    private var previous = 0f
    private var speed = 0f
    var open = initial
        private set
    var moved = false
        private set
    private var sideways = false
    private var reverseAxis = false

    fun move(dx: Float, dy: Float, time: Long): Float {
        if (!dx.isFinite() || !dy.isFinite() || !travel.isFinite() || travel <= 0f) {
            sideways = true
            return initial
        }
        if (!moved && maxOf(abs(dx), abs(dy)) > slop) {
            moved = true
            sideways = abs(dx) >= abs(dy)
            reverseAxis = !sideways && openDownward && initial < .5f && dy > 0f
        }
        if (!moved || sideways) return initial
        val delta = if (reverseAxis) -dy else dy
        val distance = when {
            delta < -slop -> -delta - slop
            delta > slop -> -delta + slop
            else -> 0f
        }
        val dt = time - lastTime
        // ACTION_UP often repeats the final MOVE position. Keep the last
        // velocity for one short release, but expire it if the finger rests.
        if (lastTime >= 0L && distance == previous && dt in 0L..48L) return open
        if (lastTime >= 0L && dt > 0L) {
            speed = if (dt > 90L || distance == previous) 0f else
                speed * .32f + ((distance - previous) / dt / density).coerceIn(-3f, 3f) * .68f
        }
        previous = distance
        lastTime = time
        open = (initial + distance / travel).coerceIn(0f, 1f)
        return open
    }

    fun finish(cancelled: Boolean, tapOnCard: Boolean): Boolean {
        if (cancelled || sideways) return initial >= .5f
        if (!moved) return tapOnCard || initial >= .5f
        if (speed < -.48f && open < .90f) return false
        if (speed >= .52f && open > .10f && (initial > .5f || previous >= density * 17f)) return true
        return if (initial >= .5f) open > .58f else open >= .42f
    }
}
