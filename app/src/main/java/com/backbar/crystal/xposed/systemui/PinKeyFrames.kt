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
    const val PRESS_MS = 150L
    const val RELEASE_MS = 245L
    val rest = PinPose()
    val held = PinPose(scale = 1.18f, shift = -.045f, light = 1f)

    fun stagger(relativeHeight: Float): Long =
        if (relativeHeight.isFinite()) (relativeHeight.coerceIn(0f, 1f) * 45).toLong() else 0L

    private fun fraction(x: Float) = if (x.isFinite()) x.coerceIn(0f, 1f) else 1f

    fun entrance(progress: Float): PinPose {
        val t = fraction(progress)
        if (t >= 1f) return rest
        val wave = exp(-3.55f * t) * cos(9.7f * t) * (1f - t * t)
        val fade = (t * 4.4f).coerceAtMost(1f)
        return PinPose(1f - .19f * wave, .45f * wave, .35f + .65f * fade * (2f - fade))
    }

    /** Retarget from the current presentation, even on a rapid tap during entry. */
    fun contact(from: PinPose, pressed: Boolean, progress: Float): PinPose {
        val t = fraction(progress)
        val target = if (pressed) held else rest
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
