package com.backbar.crystal.assistant

/** Only a completed power long-press routed by Android to its default assistant. */
internal object AssistantMotion {
    const val POWER = 6
    const val DURATION = 2450L
    const val MAX_AGE = 3000L

    fun fresh(issued: Long, now: Long) = now - issued in 0L..300L

    fun eligible(type: Int, interactive: Boolean, locked: Boolean, display: Int, animations: Boolean) =
        type == POWER && interactive && !locked && display == 0 && animations

    fun current(start: Long, now: Long, sameUser: Boolean, interactive: Boolean, locked: Boolean) =
        sameUser && interactive && !locked && now - start in 0L..MAX_AGE

    fun origin(y: Float, height: Int): Float =
        if (height > 0 && y.isFinite() && y/height in 0.18f..0.70f) y/height else .35f

    fun seconds(elapsed: Long) = elapsed.coerceIn(0L, DURATION) * .001f
}
