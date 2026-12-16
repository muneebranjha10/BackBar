package com.backbar.crystal.xposed.systemui

import kotlin.math.PI
import kotlin.math.sin

/**
 * Portrait reference, measured in the 1080 x 2416 clip. Keep the four
 * rows in Samsung's own keypad rectangle, including its sensor margins.
 */
internal object PinReference {
    const val FIRST = .466f
    const val LAST = .789f
    const val DOT_LINE = .315f
    const val DROP_MS = 790L
    const val DOTS = 6
    const val TAP_RISE_MS = 68L
    private val delays = intArrayOf(0, 108, 281, 188, 136, 223)
    private val fall = floatArrayOf(1f, .91f, .98f, .80f, .87f, .68f)

    /** Slide each whole row, including the OEM controls, in the space
     * available between adjacent rows. The first/last edges never grow.
     * Only use a normal, centered four-row portrait panel. */
    fun rowOffsets(screenHeight: Float, centers: List<Float>, heights: List<Float>,
                   safeTop: Float, safeBottom: Float): List<Float>? {
        if (centers.size != 4 || heights.size != 4 || !screenHeight.isFinite() ||
            screenHeight <= 0 || !safeTop.isFinite() || !safeBottom.isFinite() ||
            safeTop < 0 || safeBottom > screenHeight || safeBottom <= safeTop ||
            heights.any { !it.isFinite() || it <= 0f } || centers.any { !it.isFinite() }) return null
        val start = List(4) { centers[it] - heights[it] / 2 }
        val end = List(4) { centers[it] + heights[it] / 2 }
        if (start.first() < safeTop - .5f || end.last() > safeBottom + .5f ||
            (1..3).any { start[it] < end[it - 1] }) return null
        return List(4) { i ->
            val target = (FIRST + (LAST - FIRST) * i / 3f) * screenHeight
            val before = if (i == 0) start[i] - safeTop else (start[i] - end[i-1]) * .40f
            val after = if (i == 3) safeBottom - end[i] else (start[i+1] - end[i]) * .40f
            val limit = heights[i] * .17f
            (target - centers[i]).coerceIn(-before.coerceIn(0f, limit), after.coerceIn(0f, limit))
        }
    }

    /** A tap released within a frame still reaches a visible peak, then
     * transitions continuously into the same spring as an extended hold. */
    fun release(from: PinPose, progress: Float, deleting: Boolean): PinPose {
        if (!progress.isFinite() || progress >= 1f) return PinKeyFrames.rest
        if (progress <= 0f) return from
        // Complete a short tap, then progressively shorten the rise as the
        // key approaches its held pose. Avoid a jump between adjacent frames.
        val remaining = ((1f - from.light) / .65f).coerceIn(0f, 1f)
        val rise = TAP_RISE_MS.toFloat() / PinKeyFrames.RELEASE_MS * remaining
        if (progress < rise) return PinKeyFrames.contact(from, true, progress / rise, deleting)
        val peak = if (rise > 0f) PinKeyFrames.contact(from, true, 1f, deleting) else from
        return PinKeyFrames.contact(peak, false, (progress - rise) / (1f - rise), deleting)
    }

    /** Reference column centers are quarters of the screen width. Keep
     * each key in its own column with a margin for its pressed scale. */
    fun columnOffsets(width: Float, left: Float, right: Float, centers: List<Float>,
                      sizes: List<Float>): List<Float>? {
        if (!width.isFinite() || width <= 0f || !left.isFinite() || !right.isFinite() ||
            left < 0f || right > width || right <= left || centers.size != 3 || sizes.size != 3 ||
            centers.any { !it.isFinite() } || sizes.any { !it.isFinite() || it <= 0f }) return null
        val starts = List(3) { centers[it] - sizes[it] * .5f }
        val ends = List(3) { centers[it] + sizes[it] * .5f }
        if (starts.first() < left || ends.last() > right ||
            (1..2).any { starts[it] < ends[it - 1] }) return null
        return List(3) { i ->
            val pad = .09f * sizes[i]
            val before = if (i == 0) starts[i] - left else (starts[i] - ends[i-1]) * .5f - pad
            val after = if (i == 2) right - ends[i] else (starts[i+1] - ends[i]) * .5f - pad
            val limit = .13f * sizes[i]
            (width * (i + 1) * .25f - centers[i])
                .coerceIn(-before.coerceIn(0f, limit), after.coerceIn(0f, limit))
        }
    }

    data class DropStrip(val start: Float, val distance: Float, val radius: Float)

    /** The indicator box includes a large amount of blank space below its
     * center line. Fit both the glow and the drop above the first key. */
    fun dropStrip(boxTop: Float, boxHeight: Float, firstKeyTop: Float, ideal: Float,
                  screenHeight: Float, nominalRadius: Float): DropStrip? {
        if (!boxTop.isFinite() || !boxHeight.isFinite() || !firstKeyTop.isFinite() ||
            !ideal.isFinite() || !screenHeight.isFinite() || !nominalRadius.isFinite() ||
            boxHeight <= 0f || nominalRadius <= 0f || screenHeight <= 0f || boxTop < 0f) return null
        val line = boxTop + boxHeight * .5f
        val space = firstKeyTop - line
        if (space < 3.5f * nominalRadius) return null
        val r = minOf(nominalRadius, space / 7.5f)
        // The core and halo stay below the text baseline even at frame zero.
        val start = ideal.coerceIn(line + 2.6f * r, firstKeyTop - 4.8f * r)
        val distance = minOf(firstKeyTop - start - 1.65f * r, screenHeight * .061f)
        return DropStrip(start, distance, r)
    }

    data class Dot(val x: Float, val y: Float, val alpha: Float)

    /** Six decorative particles regardless of the configured PIN length.
     * x is in dot spacings, y is a fraction of the available drop. */
    fun dot(i: Int, ms: Float): Dot {
        if (i !in 0 until DOTS || !ms.isFinite() || ms < 0f || ms >= DROP_MS) return Dot(0f, 0f, 0f)
        val age = ms - delays[i]
        val t = (age / 505f).coerceIn(0f, 1f)
        val fade = 1f - t * t * (.84f + .16f * t)
        val sway = sin(ms * (PI.toFloat() * 2f / 320f)) * .18f * (1f - ms / DROP_MS)
        val x = i - (DOTS - 1) * .5f + sway
        return Dot(x, fall[i] * t * (.82f + .18f * t), fade)
    }
}
