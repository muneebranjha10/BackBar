package com.backbar.crystal.xposed.systemui

/**
 * Bound layout recovery by elapsed time, not by frame count. Only an already
 * folded, still safe group may reuse its last position. Never retain row data.
 */
internal class StackStability {
    private var deadline = -1L
    private var quietUntil = -1L
    val retrying get() = deadline >= 0L

    fun committed() { deadline = -1L }
    fun released(now: Long) {
        deadline = -1L
        quietUntil = now + 850L
    }
    fun playEntrance(now: Long) = now >= quietUntil

    fun keep(now: Long, folded: Boolean, sameWindow: Boolean, eligible: Boolean): Boolean {
        if (!folded || !sameWindow || !eligible) return false
        if (!retrying) deadline = now + 420L
        return now < deadline
    }

    companion object {
        fun separated(top: Float, bottom: Float, otherTop: Float, otherHeight: Int,
                      density: Float): Boolean {
            if (!top.isFinite() || !bottom.isFinite() || bottom <= top || otherHeight <= 0 ||
                !density.isFinite() || density <= 0f || !otherTop.isFinite()) return false
            val gap = density*4f
            return otherTop + otherHeight + gap <= top || bottom + gap <= otherTop
        }

        // Rebase a folded group by the measured card heights, never by the
        // temporary list translation used by the platform during insertion.
        fun front(bottom: Float, firstHeight: Int, layers: Int, step: Float): Float =
            bottom - firstHeight - layers*step

        fun allowLayout(focused: Boolean, hasDeck: Boolean, changingInsets: Boolean) =
            hasDeck || (focused && !changingInsets)
    }
}
