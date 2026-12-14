package com.backbar.crystal.xposed.systemui

/** Gesture-only routing. No authentication or notification visibility decisions. */
internal object LockscreenGesturePolicy {
    enum class Route { STOCK, CANCEL, NOTIFICATIONS }
    private const val BOTTOM_DP = 80f
    private const val MIN_UP_DP = 40f

    fun route(startY: Float, bottom: Float, dx: Float, dy: Float,
        density: Float, touchSlop: Float): Route {
        if (!startY.isFinite() || !bottom.isFinite() || !dx.isFinite() ||
            !dy.isFinite() || !density.isFinite() || density <= 0f ||
            !touchSlop.isFinite() || touchSlop < 0f || startY > bottom) return Route.STOCK
        val distance = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
        if (distance <= touchSlop) return Route.STOCK
        val upward = -dy >= maxOf(MIN_UP_DP * density, touchSlop) &&
            -dy > kotlin.math.abs(dx)
        val fromBottom = bottom - startY <= BOTTOM_DP * density
        return when {
            fromBottom && upward -> Route.STOCK
            !fromBottom && upward -> Route.NOTIFICATIONS
            else -> Route.CANCEL
        }
    }
}
