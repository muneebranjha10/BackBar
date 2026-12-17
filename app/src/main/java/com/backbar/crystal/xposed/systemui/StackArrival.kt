package com.backbar.crystal.xposed.systemui

/** Coalesce Samsung's measurements into one change of membership.
 * Waiting is allowed only while every existing card is still safe to show. */
internal class StackArrival {
    enum class Action { IDLE, HOLD, COMMIT }
    private var quietAt = 0L
    var pending = false
        private set

    fun reset() {
        pending = false
        quietAt = 0L
    }

    fun decide(now: Long, changed: Boolean, moving: Boolean, safe: Boolean): Action {
        if (!safe) {
            reset()
            return Action.COMMIT
        }
        if (changed || moving) {
            pending = true
            quietAt = now + QUIET_MS
        }
        if (!pending) return Action.IDLE
        if (now < quietAt) return Action.HOLD
        reset()
        return Action.COMMIT
    }

    companion object {
        const val QUIET_MS = 36L
        const val DURATION_MS = 340L

        /** Never use a previously assigned presentation value as a native baseline. */
        fun baseline(previous: Float, assigned: Float, current: Float): Float =
            if (current.isFinite() && current != assigned) current else previous

        fun mix(start: Float, end: Float, progress: Float): Float = when {
            !progress.isFinite() || progress >= 1f -> end
            progress <= 0f -> start
            else -> start + (end - start) * progress
        }
    }
}
