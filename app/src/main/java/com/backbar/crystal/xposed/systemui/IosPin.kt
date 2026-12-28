/*
 * Liquid button interaction based on Kyant's AndroidLiquidGlass 2.0.1
 * LiquidButton and InteractiveHighlight, Apache-2.0. Changes: measured motion
 * with no gesture listener, a brief-tap envelope and independent row tracks.
 * See assets/licenses/android_liquid_glass_apache.txt.
 */
package com.backbar.crystal.xposed.systemui

internal object IosPin {
    const val OPEN = 400L
    const val DOWN = 180L
    const val UP = 760L
    const val GROWTH = .20f

    // Only bridge a missing frame inside the same visible PIN session.
    fun canReuseBackdrop(owner: Int, current: Int, sameSize: Boolean,
                         sameGeneration: Boolean, visible: Boolean): Boolean =
        owner >= 0 && current == owner && sameSize && sameGeneration && visible

    private val groups = arrayOf("", "", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
    fun englishLabel(label: CharSequence): CharSequence {
        val value = label.singleOrNull()?.digitToIntOrNull() ?: return label
        return if (label[0] in '0'..'9') label else value.toString()
    }
    fun legend(staticLabel: CharSequence): String =
        staticLabel.singleOrNull()?.digitToIntOrNull()?.let { groups[it] }.orEmpty()

    // The top rows fan outward first. The last row opens downwards
    // a few frames later. Keep the drawn centers inside their real keys.
    private val openMs = floatArrayOf(0f, 35f, 78f, 124f, 186f, 250f, 320f)
    private val pop = PinKeyFrames.Track(openMs, .76f, .866f, .977f, 1.052f, 1.018f, .994f, 1f)
    private val spread = PinKeyFrames.Track(openMs, 1f, .76f, .29f, .06f, -.024f, -.006f, 0f)
    private val reveal = PinKeyFrames.Track(floatArrayOf(0f, 36f, 78f, 133f), 0f, .40f, .86f, 1f)

    fun entrance(row: Int, column: Int, progress: Float, panelMoving: Boolean = false): PinPose {
        if (!progress.isFinite() || progress >= 1f) return PinKeyFrames.rest
        val delay = if (row == 3) 80f else row * 12f
        val ms = progress.coerceAtLeast(0f) * OPEN - delay
        // Samsung may already be translating the whole keypad. In that case
        // retain the row timing but avoid an additional translation.
        val drift = if (panelMoving) 0f else spread(ms)
        return PinPose(scale = pop(ms), alpha = reveal(ms),
            lateral = if (row == 3) 0f else (1 - column) * .17f * drift,
            shift = when (row) { 0 -> .125f; 1 -> .01f; 2 -> -.105f; else -> -.25f } * drift)
    }

    // Two adjacent keys may both be springing back during fast typing.
    // Leave room between their rims on the compressed fingerprint grid.
    fun growth(diameter: Int, spacing: Int): Float =
        if (diameter <= 0 || spacing <= diameter) 0f
        else (spacing.toFloat() / diameter - 1f - .035f).coerceIn(0f, GROWTH)

    // Refraction follows the moving silhouette. Exposure has a longer tail,
    // so using the brightness for both would keep the lens inflated on recoil.
    fun expansion(scale: Float, growth: Float): Float =
        if (growth > 0f && scale.isFinite()) ((scale - 1f) / growth).coerceIn(0f,1f) else 0f

    // Radius of the unobscured rim relative to the resting diameter.
    // Time is in milliseconds. Expansion and exposure are independent.
    private val riseMs = floatArrayOf(0f, 28f, 56f, 83f, 111f, 139f, 167f, 180f)
    private val inflate = PinKeyFrames.Track(riseMs, 0f, .29f, .55f, .75f, .90f, .95f, 1f, 1f)
    private val expose = PinKeyFrames.Track(riseMs, 0f, .35f, .67f, .86f, .95f, .99f, 1f, 1f)
    private val fallMs = floatArrayOf(0f, 42f, 70f, 98f, 126f, 153f, 181f, 209f, 237f,
        264f, 292f, 320f, 348f, 376f, 403f, 431f, 459f, 487f, 514f, 580f)
    private val recoil = PinKeyFrames.Track(fallMs, 1f, .95f, .85f, .75f, .60f, .45f, .30f,
        .20f, .05f, 0f, -.10f, -.15f, -.15f, -.15f, -.15f, -.10f, -.05f, -.05f, 0f, 0f)
    private val radiance = PinKeyFrames.Track(fallMs, 1f, .97f, .91f, .83f, .74f, .64f,
        .55f, .47f, .42f, .39f, .35f, .32f, .29f, .26f, .20f, .16f, .11f, .06f, .03f, 0f)

    // Continue the same time track across UP. Inferring time from scale
    // shortens the attack on a quick tap because inflation is nonlinear.
    fun release(origin: PinPose, elapsedDown: Float, progress: Float, growth: Float): PinPose {
        val elapsed = elapsedDown.coerceIn(0f, DOWN.toFloat()) + progress * UP
        if (!elapsed.isFinite() || elapsed >= UP) return PinKeyFrames.rest
        if (elapsed < DOWN) return contact(origin, true, elapsed / DOWN, growth)
        val age = elapsed - DOWN
        return PinPose(scale = 1f + growth * recoil(age), light = radiance(age))
    }

    fun contact(from: PinPose, pressed: Boolean, progress: Float, growth: Float = GROWTH): PinPose {
        val t = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 1f
        if (t <= 0f) return from
        val peak = 1f + growth
        if (t >= 1f) return if (pressed) PinPose(scale = peak, light = 1f) else PinKeyFrames.rest
        // Complete short taps from the current pose, even for a drawable pulse
        // that began and ended between frames. A held key can release directly.
        val rise = if (pressed || growth <= 0f) DOWN.toFloat() else DOWN *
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
