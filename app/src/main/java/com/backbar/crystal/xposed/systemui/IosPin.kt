/*
 * Spring parameters and scale adapted from Kyant's AndroidLiquidGlass 2.0.1
 * LiquidButton and InteractiveHighlight, Apache-2.0. Changes: analytic motion
 * with no gesture listener, a brief-tap envelope and independent row tracks.
 * See assets/licenses/android_liquid_glass_apache.txt.
 */
package com.backbar.crystal.xposed.systemui

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

internal object IosPin {
    const val OPEN = 710L
    const val DOWN = 590L
    const val UP = 690L

    private val groups = arrayOf("", "", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
    fun legend(staticLabel: CharSequence): String =
        staticLabel.singleOrNull()?.digitToIntOrNull()?.let { groups[it] }.orEmpty()

    // Zero-slope interpolation through positions relative to the resting diameter.
    private val time = floatArrayOf(0f, 50f, 100f, 175f, 255f, 345f, 430f, 535f, 630f, 710f)
    private val spread = floatArrayOf(.56f, .92f, 1.13f, 1.06f, .973f, .987f, 1.01f, 1f, 1f, 1f)
    private val size = floatArrayOf(.58f, .92f, 1.103f, 1.034f, .97f, .988f, 1.01f, 1f, 1f, 1f)
    private val rows = arrayOf(
        floatArrayOf(1.11f, .61f, .16f, .015f, .01f, 0f, 0f, 0f, 0f, 0f),
        floatArrayOf(.45f, .36f, .30f, .17f, .06f, .006f, -.012f, 0f, 0f, 0f),
        floatArrayOf(-.39f, .13f, .47f, .33f, .14f, -.015f, -.015f, 0f, 0f, 0f),
        floatArrayOf(-1.22f, -.74f, -.18f, .13f, .32f, .34f, .26f, .09f, -.02f, 0f)
    )

    fun entrance(row: Int, column: Int, progress: Float): PinPose {
        if (!progress.isFinite() || progress >= 1f) return PinKeyFrames.rest
        val ms = progress.coerceAtLeast(0f) * OPEN
        var i = 0
        while (i < time.lastIndex - 1 && time[i+1] < ms) i++
        val f = (ms - time[i]) / (time[i+1] - time[i])
        fun at(track: FloatArray) = track[i] + (track[i+1] - track[i]) * f * f * (3f - 2f * f)
        val a = ((ms - row * 5f) / 154f).coerceIn(0f, 1f)
        return PinPose(at(size), at(rows[row]), a * a * (3f - 2f * a),
            lateral = (column - 1) * 1.33f * (at(spread) - 1f))
    }

    // Unit step response of spring(dampingRatio = .5, stiffness = 300).
    private fun response(ms: Float): Float {
        val t = ms * .001f
        val decay = sqrt(300f) * .5f
        return 1f - exp(-decay * t) * (cos(15f * t) + decay / 15f * sin(15f * t))
    }

    fun contact(from: PinPose, pressed: Boolean, progress: Float, growth: Float): PinPose {
        val t = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 1f
        if (t <= 0f) return from
        val held = PinPose(scale = 1f + growth, light = 1f)
        if (t >= 1f) return if (pressed) held else PinKeyFrames.rest
        val ms = t * (if (pressed) DOWN else UP)
        fun mix(a: PinPose, b: PinPose, f: Float): PinPose {
            val k = f.coerceIn(0f, 1f)
            return PinPose(a.scale + (b.scale - a.scale) * f, a.shift * (1f - k),
                a.alpha + (1f - a.alpha) * k, (a.light + (b.light - a.light) * f).coerceIn(0f, 1f),
                a.lateral * (1f - k), a.stretch * (1f - k))
        }
        if (pressed) {
            val p = mix(from, held, response(ms))
            return p.copy(stretch = p.stretch + growth * .48f * sin(ms * .024f) * exp(-ms * .008f))
        }
        // When DOWN and UP occur within one frame complete the rise first.
        val rise = 78f * (1f - from.light)
        if (ms < rise) {
            val u = ms / rise
            return mix(from, held, u * u * (3f - 2f * u))
        }
        val peak = if (rise > 0f) held else from
        val p = mix(peak, PinKeyFrames.rest, response(ms - rise))
        val wave = growth * .45f * sin((ms - rise) * .025f) * exp(-(ms - rise) * .008f)
        return p.copy(stretch = p.stretch - wave)
    }
}
