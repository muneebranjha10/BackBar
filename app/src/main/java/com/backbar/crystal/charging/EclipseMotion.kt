package com.backbar.crystal.charging

import kotlin.math.roundToInt

internal object EclipseMotion {
    fun envelope(t: Float) = if (t.isFinite()) smooth((t-.15f)/.15f) * smooth((5.86f-t)/.32f) else 0f
    // Even without the shader, the wallpaper shows through the local circle.
    fun fallbackAlpha(t: Float) = (155f * envelope(t)).roundToInt()

    fun smooth(x: Float): Float = x.coerceIn(0f,1f).let { it * it * (3 - 2 * it) }
    private fun peak(x: Float) = 1f / (1 + x * x)

    // Same timebase, overshoot and damping as the 60 Hz Eclipse render.
    fun radius(t: Float): Float {
        val u = t - 1.11f
        return 202f * smooth(u / .61f) * (1 + .115f * peak((u - .61f) / .135f) -
            .045f * peak((u - .89f) / .17f)) * smooth((5.18f - t) / .63f) * .868f
    }
    fun opacity(t: Float) = smooth((t - 1.57f) / .48f) * smooth((4.91f - t) / .38f)
    fun sweep(t: Float, percent: Int) = 3.6f * percent.coerceIn(0,100) * smooth((t - 1.47f) / 1.21f)
    fun level(raw: Int, scale: Int): Int? =
        if (scale > 0 && raw in 0..scale) (100f * raw / scale).roundToInt() else null
}

/** Seed from the sticky battery intent. Only a new connection starts playback. */
internal class PlugEvents {
    private var last: Boolean? = null
    fun connected(plugged: Boolean): Boolean {
        val start = last == false && plugged
        last = plugged
        return start
    }
}
