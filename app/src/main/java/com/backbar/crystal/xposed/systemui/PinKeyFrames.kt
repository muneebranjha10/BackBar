package com.backbar.crystal.xposed.systemui

import kotlin.math.abs

/** Displacements are fractions of the resting circle diameter. */
internal data class PinPose(
    val scale: Float = 1f,
    val shift: Float = 0f,
    val alpha: Float = 1f,
    val light: Float = 0f,
    val lateral: Float = 0f,
    val stretch: Float = 0f
)

internal object PinKeyFrames {
    const val ARRIVE_MS = 610L
    const val PRESS_MS = 165L
    const val HOLD_MS = 1020L
    const val RELEASE_MS = 685L
    val rest = PinPose()
    val held = PinPose(scale = 1.185f, light = 1f)
    val erase = PinPose(scale = 1.12f, light = 1f)

    enum class Phase { ARRIVE, PRESS, RELEASE, KEEP }

    fun phase(entering: Boolean, wasDown: Boolean, down: Boolean, pulse: Boolean = false) = when {
        down && !wasDown -> Phase.PRESS
        !down && (wasDown || pulse) -> Phase.RELEASE
        entering && !down -> Phase.ARRIVE
        else -> Phase.KEEP
    }

    private fun fraction(x: Float) = if (x.isFinite()) x.coerceIn(0f, 1f) else 1f
    fun samsungRows(counts: List<Int>) = counts == listOf(3, 3, 3, 1)

    fun radius(width: Int, height: Int, stroke: Float): Float {
        if (width <= 0 || height <= 0 || !stroke.isFinite() || stroke < 0f) return 0f
        return ((minOf(width, height) - stroke) * .5f).coerceAtLeast(0f)
    }

    // Shape-preserving cubic interpolation between measured poses. A local
    // maximum has zero velocity, with no extra extrema at low refresh rates.
    internal class Track(private val times: FloatArray, vararg values: Float) {
        private val y = values
        private val slope = FloatArray(times.size) { i ->
            if (i == 0 || i == times.lastIndex) 0f else {
                val a = (y[i] - y[i-1]) / (times[i] - times[i-1])
                val b = (y[i+1] - y[i]) / (times[i+1] - times[i])
                if (a * b <= 0f) 0f else 2f * a * b / (a + b)
            }
        }
        operator fun invoke(ms: Float): Float {
            if (ms <= 0f) return y[0]
            if (!ms.isFinite() || ms >= times.last()) return y.last()
            var i = 0
            while (times[i + 1] < ms) i++
            val duration = times[i+1] - times[i]
            val t = (ms - times[i]) / duration
            val v = 1f - t
            return y[i] + t*t*(3f-2f*t)*(y[i+1]-y[i]) +
                duration*t*v*(v*slope[i] - t*slope[i+1])
        }
    }

    // Relative to when the keypad starts appearing through the blur.
    private val openTime = floatArrayOf(0f, 34f, 67f, 117f, 184f, 234f, 300f, 350f, 400f, 510f, 610f)
    private val rise = Track(openTime, .27f, .08f, -.111f, -.217f, -.186f, -.107f, -.024f, .021f, .025f, .012f, 0f)
    private val expand = Track(openTime, 1.02f, 1.096f, 1.159f, 1.16f, 1.112f, 1.063f, 1.014f, .991f, .986f, .998f, 1f)
    private val fadeIn = Track(floatArrayOf(0f, 34f, 67f, 117f), 0f, .51f, .946f, 1f)

    fun entrance(progress: Float, nativeArrival: Boolean = false): PinPose {
        val ms = fraction(progress) * ARRIVE_MS
        if (ms >= ARRIVE_MS) return rest
        // Samsung already fades and lifts the entire panel. Preserve that
        // parent transform and add only the upward overshoot in that case.
        val y = if (nativeArrival) minOf(rise(ms), 0f) else rise(ms)
        return PinPose(expand(ms), y, if (nativeArrival) 1f else fadeIn(ms))
    }

    private val enlarge = Track(floatArrayOf(0f, 42f, 92f, 140f, 165f), 0f, .70f, .925f, .99f, 1f)
    private val brighten = Track(floatArrayOf(0f, 42f, 92f, 140f, 165f), 0f, .42f, .74f, .95f, 1f)
    private val outTime = floatArrayOf(0f, 44f, 95f, 145f, 195f, 244f, 296f, 376f, 456f, 565f, 685f)
    private val recoil = Track(outTime, 1f, .924f, .61f, .156f, -.19f, -.378f, -.325f, -.084f, .121f, -.021f, 0f)
    private val driftBack = Track(outTime, 1f, .774f, .395f, .061f, -.236f, -.3f, -.21f, .01f, .083f, -.013f, 0f)
    private val dim = Track(outTime, 1f, .759f, .437f, .211f, .084f, .03f, .008f, 0f, 0f, 0f, 0f)

    fun contact(from: PinPose, pressed: Boolean, progress: Float, deleting: Boolean = false): PinPose {
        val t = fraction(progress)
        val target = if (!pressed) rest else if (deleting) erase else held
        if (t >= 1f) return target
        if (t == 0f) return from
        val time = t * (if (pressed) PRESS_MS else RELEASE_MS)
        val wave = if (pressed) 1f - enlarge(time) else recoil(time)
        val offset = if (pressed) wave else driftBack(time)
        val glow = if (pressed) 1f - brighten(time) else dim(time)
        return PinPose(
            target.scale + (from.scale - target.scale) * wave,
            from.shift * offset,
            1f - (1f - from.alpha) * abs(glow),
            target.light + (from.light - target.light) * glow,
            from.lateral * offset
        )
    }

    // The reference shows two different trajectories on extended holds.
    // Use an autonomous, bounded path. No pointer positions or input data.
    private val holdTime = floatArrayOf(0f, 50f, 120f, 220f, 340f, 490f, 585f, 680f, 790f, 910f, 1020f)
    private val across = Track(holdTime, 0f, -.005f, -.035f, -.067f, -.081f, -.079f, -.074f, -.044f, .017f, .07f, .076f)
    private val down = Track(holdTime, 0f, .005f, .021f, .05f, .086f, .105f, .106f, .092f, .093f, .065f, .052f)
    private val right = Track(holdTime, 0f, 0f, .025f, .038f, .05f, .055f, .061f, .065f, .067f, .064f, .062f)
    private val up = Track(holdTime, 0f, 0f, -.024f, -.044f, -.06f, -.07f, -.08f, -.085f, -.086f, -.081f, -.08f)

    fun sustain(from: PinPose, progress: Float, deleting: Boolean, topRow: Boolean): PinPose {
        val ms = fraction(progress) * HOLD_MS
        val p = contact(from, true, ms / PRESS_MS, deleting)
        if (deleting || ms == 0f) return p
        return p.copy(
            lateral = p.lateral + if (topRow) across(ms) else right(ms),
            shift = p.shift + if (topRow) down(ms) else up(ms)
        )
    }
}
