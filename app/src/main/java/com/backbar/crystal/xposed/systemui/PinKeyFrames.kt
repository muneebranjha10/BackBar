package com.backbar.crystal.xposed.systemui

import kotlin.math.cos
import kotlin.math.exp

/** Draw-only, dimensionless poses. A shift of one is one key diameter. */
internal data class PinPose(
    val scale: Float = 1f,
    val shift: Float = 0f,
    val alpha: Float = 1f,
    val light: Float = 0f
)

internal object PinKeyFrames {
    const val ARRIVE_MS = 510L
    const val PRESS_MS = 135L
    const val RELEASE_MS = 245L
    val rest = PinPose()
    val held = PinPose(scale = 1.18f, shift = -.028f, light = 1f)
    val erase = PinPose(scale = 1.12f, shift = -.025f, light = 1f)

    enum class Phase { ARRIVE, PRESS, RELEASE, KEEP }

    // Re-inflation and a re-enabled delete key are not panel entrances.
    // During a hold keep the final transform until Samsung releases it.
    fun phase(entering: Boolean, wasDown: Boolean, down: Boolean) = when {
        down && !wasDown -> Phase.PRESS
        !down && wasDown -> Phase.RELEASE
        entering && !down -> Phase.ARRIVE
        else -> Phase.KEEP
    }

    fun stagger(relativeHeight: Float): Long =
        if (relativeHeight.isFinite()) (relativeHeight.coerceIn(0f, 1f) * 45).toLong() else 0L

    private fun fraction(x: Float) = if (x.isFinite()) x.coerceIn(0f, 1f) else 1f

    /** The complete Samsung number pad has three full rows and one centered key. */
    fun samsungRows(counts: List<Int>) = counts == listOf(3, 3, 3, 1)

    /** Fit the stroke just inside the real oval, including odd pixel sizes. */
    fun radius(width: Int, height: Int, stroke: Float): Float {
        if (width <= 0 || height <= 0 || !stroke.isFinite() || stroke < 0f) return 0f
        return ((minOf(width, height) - stroke) * .5f).coerceAtLeast(0f)
    }

    fun entrance(progress: Float, nativeArrival: Boolean = false): PinPose {
        val t = fraction(progress)
        if (t >= 1f) return rest
        val wave = exp(-3.38f * t) * cos(10.2f * t) * (1f - t * t)
        // Samsung already drives translation and alpha. Add only the overshoot
        // and the scale response instead of starting a second fade and slide.
        val light = .62f * (4f * t * (1f - t)) * (1f - t)
        if (nativeArrival) return PinPose(1f - .19f * wave, minOf(0f, .35f * wave), light = light)
        val fade = (t * 4.4f).coerceAtMost(1f)
        return PinPose(1f - .19f * wave, .61f * wave, .35f + .65f * fade * (2f - fade), light)
    }

    /** Retarget from the current presentation, even on a rapid tap during entry. */
    fun contact(from: PinPose, pressed: Boolean, progress: Float, deleting: Boolean = false): PinPose {
        val t = fraction(progress)
        val target = if (!pressed) rest else if (deleting) erase else held
        if (t >= 1f) return target
        if (t == 0f) return from
        val remaining = 1f - t
        val wave = if (pressed) remaining * remaining * remaining
            else exp(-4.0f * t) * cos(6.7f * t) * remaining
        return PinPose(
            target.scale + (from.scale - target.scale) * wave,
            target.shift + (from.shift - target.shift) * wave,
            1f - (1f - from.alpha) * remaining * remaining,
            target.light + (from.light - target.light) * remaining * remaining * remaining
        )
    }
}
