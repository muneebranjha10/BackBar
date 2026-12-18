/*
 * Liquid button interaction based on Kyant's AndroidLiquidGlass 2.0.1
 * LiquidButton and InteractiveHighlight, Apache-2.0. Changes: measured motion
 * with no gesture listener, a brief-tap envelope and independent row tracks.
 * See assets/licenses/android_liquid_glass_apache.txt.
 */
package com.backbar.crystal.xposed.systemui

internal object IosPin {
    const val OPEN = 710L
    const val DOWN = 180L
    const val UP = 760L
    const val GROWTH = .20f

    // Only bridge a missing frame inside the same visible PIN session.
    fun canReuseBackdrop(owner: Int, current: Int, sameSize: Boolean,
                         sameGeneration: Boolean, visible: Boolean): Boolean =
        owner >= 0 && current == owner && sameSize && sameGeneration && visible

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

    // Radius of the unobscured rim relative to the resting diameter.
    // Time is in milliseconds. Expansion and exposure are independent.
    private val riseMs = floatArrayOf(0f, 28f, 56f, 83f, 111f, 139f, 167f, 180f)
    private val inflate = PinKeyFrames.Track(riseMs, 0f, .29f, .55f, .75f, .90f, .95f, 1f, 1f)
    private val expose = PinKeyFrames.Track(riseMs, 0f, .35f, .67f, .86f, .95f, .99f, 1f, 1f)
    private val fallMs = floatArrayOf(0f, 42f, 70f, 98f, 126f, 153f, 181f, 209f, 237f,
        264f, 292f, 320f, 348f, 376f, 403f, 431f, 459f, 487f, 514f, 580f)
    private val recoil = PinKeyFrames.Track(fallMs, 1f, .95f, .85f, .75f, .60f, .45f, .30f,
        .20f, .05f, 0f, -.10f, -.15f, -.15f, -.15f, -.15f, -.10f, -.05f, -.05f, 0f, 0f)
    private val radiance = PinKeyFrames.Track(fallMs, 1f, .95f, .89f, .82f, .71f, .59f,
        .48f, .41f, .36f, .30f, .25f, .20f, .20f, .16f, .11f, .07f, .05f, .02f, 0f, 0f)

    fun contact(from: PinPose, pressed: Boolean, progress: Float, growth: Float = GROWTH): PinPose {
        val t = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 1f
        if (t <= 0f) return from
        val peak = 1f + growth
        if (t >= 1f) return if (pressed) PinPose(scale = peak, light = 1f) else PinKeyFrames.rest
        // Complete short taps from the current pose, even for a drawable pulse
        // that began and ended between frames. A held key can release directly.
        val rise = if (pressed) DOWN.toFloat() else DOWN *
            ((peak - from.scale) / growth).coerceIn(0f, 1f)
        val ms = t * (if (pressed) DOWN else UP)
        if (ms < rise) {
            val age = ms * DOWN / rise
            val k = 1f - inflate(age)
            val dim = 1f - expose(age)
            return PinPose(peak + (from.scale - peak) * k, from.shift * k,
                1f - (1f - from.alpha) * dim, 1f - (1f - from.light) * dim,
                from.lateral * k, from.stretch * k)
        }
        val age = ms - rise
        return PinPose(scale = 1f + growth * recoil(age), light = radiance(age))
    }
}
