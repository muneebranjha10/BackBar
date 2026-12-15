package com.backbar.crystal.xposed.systemui

/** A readiness reply belongs to exactly one pointer stream and one launcher. */
internal class CoverGestureGate<T : Any> {
    private var source: T? = null
    private var started = -1L
    private var ready = false

    fun begin(target: T, downTime: Long) {
        source = target
        started = downTime
        ready = false
    }

    fun acknowledge(target: T, downTime: Long) {
        if (source === target && started == downTime) ready = true
    }

    fun take(target: T?, downTime: Long, now: Long): Boolean {
        val result = ready && source === target && started == downTime && fresh(downTime, now)
        clear()
        return result
    }

    fun clear() {
        source = null
        started = -1L
        ready = false
    }

    companion object {
        fun fresh(downTime: Long, now: Long) = downTime >= 0 && now >= downTime && now - downTime <= 500L
    }
}
