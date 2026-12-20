package com.backbar.crystal.xposed.launcher

import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Normalized to the 360 x 792 preview. Destination coordinates come from Home.
 * Each view owns a reusable pose so the animation loop creates no per-icon objects.
 */
internal object UnlockFlight {
    enum class Kind { DOCK, ICON, WIDGET, INDICATOR }

    fun duration(value: Float): Long {
        val level = GlassLevel.FLUID_UNLOCK_DURATION
        return (value.takeIf { it.isFinite() } ?: PrefKeys.DEFAULT_FLUID_UNLOCK_DURATION)
            .coerceIn(level.min, level.max).roundToInt().toLong()
    }

    private val offsets = floatArrayOf(.14f, .6f, 0f, 1.1f)
    private val bend = floatArrayOf(0f, -9f, -25f, -17f)
    private val lift = floatArrayOf(8f, 12f, 4f, 13f)

    private fun smooth(x: Float): Float {
        val u = x.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    class Pose(kind: Kind, x: Float, y: Float, rowFromBottom: Int, rows: Int, hasDock: Boolean) {
        private val widget = kind == Kind.WIDGET
        private val indicator = kind == Kind.INDICATOR
        private val column = (x * 4).toInt().coerceIn(0, 3)
        private val originX = (if (widget) .5f else 184f / 360f) - x
        private val originY = (if (widget) 226f else 221f + column * 12f) / 792f - y
        // Preserve dock-first timing on denser and sparser grids.
        private val stage = when {
            kind != Kind.ICON -> 0f
            hasDock -> 1f + 3f * rowFromBottom / (rows - 1).coerceAtLeast(1)
            else -> 4f * rowFromBottom / (rows - 1).coerceAtLeast(1)
        }
        private val start = when {
            indicator -> .2f
            widget -> 15.2f + if (x > .5f) .54f else 0f
            else -> .4f + 3.02f * stage + offsets[column]
        }
        private val span = if (widget) 7f else if (indicator) 1f else 8.2f
        var dx = 0f
            private set
        var dy = 0f
            private set
        var scale = 1f
            private set
        var alpha = 0f
            private set

        fun sample(fraction: Float) {
            val q = ((24f * fraction - start) / span).coerceIn(0f, 1f)
            val p = smooth(q)
            if (indicator || q >= 1f) {
                dx = 0f
                dy = 0f
                scale = 1f
                alpha = p
            } else if (widget) {
                dx = originX * (1f - p)
                dy = originY * (1f - p)
                scale = .14f + .86f * p
                alpha = smooth(p * 4f)
            } else {
                val angle = q * Math.PI.toFloat()
                dx = originX * (1f - p).pow(1.25f) + bend[column] / 360f * sin(angle)
                dy = originY * (1f - p) - lift[column] / 792f * sin(2f * angle)
                scale = .14f + .86f * smooth(q * 1.12f)
                alpha = smooth(q * 6f)
            }
        }
    }
}
