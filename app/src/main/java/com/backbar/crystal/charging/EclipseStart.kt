package com.backbar.crystal.charging

/** Small delivery window shared by the real plug/screen-on entry point.
 * Never wake a display. Only retry after Android wakes it, or when its
 * visible display/battery reading has not finished settling. */
internal class EclipseStart {
    enum class Route { STOP, WAIT, RETRY, PLAY }
    private var expiresAt = Long.MIN_VALUE

    fun request(now: Long) { expiresAt = now + WINDOW_MS }
    fun clear() { expiresAt = Long.MIN_VALUE }
    fun isLive(now: Long) = now < expiresAt

    fun screen(now: Long, interactive: Boolean, displayOn: Boolean, reading: Boolean, waking: Boolean): Route =
        when {
            !isLive(now) -> Route.STOP
            !interactive -> if (waking) Route.RETRY else Route.WAIT
            !displayOn || !reading -> Route.RETRY
            else -> Route.PLAY
        }

    companion object {
        const val RETRY_MS = 120L
        const val WINDOW_MS = 3500L
    }
}
