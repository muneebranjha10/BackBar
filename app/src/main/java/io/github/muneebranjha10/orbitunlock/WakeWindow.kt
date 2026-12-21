package io.github.muneebranjha10.orbitunlock

/** Only a fresh USER_PRESENT broadcast can arm the Home fallback. */
internal class WakeWindow {
    private var until = 0L
    fun open(now: Long) { until = now + 440L }
    fun active(now: Long) = now < until
    fun clear() { until = 0L }
}
