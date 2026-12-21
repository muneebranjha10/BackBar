package com.backbar.crystal.xposed.launcher

import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.xposed.launcher.UnlockTracks.LAST
import com.backbar.crystal.xposed.launcher.UnlockTracks.STRIDE
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One linear clock for the entire unlock, independent of display refresh rate. */
internal object UnlockFlight {
    enum class Kind { DOCK, ICON, WIDGET, INDICATOR }

    fun duration(value: Float): Long {
        val level = GlassLevel.FLUID_UNLOCK_DURATION
        return (value.takeIf { it.isFinite() } ?: PrefKeys.DEFAULT_FLUID_UNLOCK_DURATION)
            .coerceIn(level.min, level.max).roundToInt().toLong()
    }

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Select the reference slot by position, never by app name. Interpolate
     * between neighboring trajectories on different grids. The landing offset
     * ramps in as the tile grows so that every tile ends at its live location.
     */
    class Pose(private val kind: Kind, private val x: Float, private val y: Float,
               rowFromBottom: Int, rows: Int) {
        private val widget = kind == Kind.WIDGET
        private val points: FloatArray
        private val end = LAST * STRIDE
        private val offsetX: Float
        private val offsetY: Float
        private val widthRange: Float

        init {
            val col = when {
                widget -> ((x * 360f - 98f) / 165f).coerceIn(0f, 1f)
                x * 360f < 139f -> ((x * 360f - 55f) / 84f).coerceAtLeast(0f)
                x * 360f < 224f -> 1f + (x * 360f - 139f) / 85f
                else -> (2f + (x * 360f - 224f) / 85f).coerceAtMost(3f)
            }
            val row = when (kind) {
                Kind.WIDGET -> 5f
                Kind.ICON -> 1f + 3f * (rowFromBottom.toFloat() / (rows - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                else -> 0f
            }
            val start = row.toInt() * 4 + col.toInt()
            val right = if (col > col.toInt()) 1 else 0
            val up = if (row > row.toInt()) 4 else 0
            val a = UnlockTracks.tracks[start]
            points = if (right == 0 && up == 0) a else {
                val b = UnlockTracks.tracks[start + right]
                val c = UnlockTracks.tracks[start + up]
                val d = UnlockTracks.tracks[start + up + right]
                val fx = col - col.toInt()
                val fy = row - row.toInt()
                FloatArray(a.size) { i ->
                    val bottom = a[i] + (b[i] - a[i]) * fx
                    val top = c[i] + (d[i] - c[i]) * fx
                    bottom + (top - bottom) * fy
                }
            }
            offsetX = x - points[end] / 360f
            offsetY = y - points[end + 1] / 792f
            widthRange = (points[end + 2] - points[2]).coerceAtLeast(1f)
        }

        var dx = 0f
            private set
        var dy = 0f
            private set
        var scale = 1f
            private set
        var alpha = 0f
            private set
        var labelAlpha = 0f
            private set
        var trailX = 0f
            private set
        var trailY = 0f
            private set
        var exposure = 0f
            private set

        private fun value(key: Float, channel: Int): Float {
            val index = key.toInt()
            val pos = index * STRIDE + channel
            if (index == LAST) return points[pos]
            return points[pos] + (points[pos + STRIDE] - points[pos]) * (key - index)
        }

        private fun landing(w: Float) = smooth((w - points[2]) / widthRange)

        // Keep the live tile inside its native clipping region even if
        // rendering stalls before the next animation frame.
        fun visibleScale() = scale.coerceIn(.68f,1.12f)
        fun travelX(screen: Float, tile: Float) = (dx*screen).coerceIn(-tile*.22f,tile*.22f)
        fun travelY(screen: Float, tile: Float) = (dy*screen).coerceIn(-tile*.28f,tile*.28f)

        fun sample(fraction: Float) {
            val u = fraction.coerceIn(0f, 1f)
            if (kind == Kind.INDICATOR) {
                alpha = smooth((u * 160f - 1f) / 8f)
                return
            }
            val key = u * LAST
            val w = value(key, 2)
            val mix = landing(w)
            dx = value(key, 0) / 360f - x + offsetX * mix
            dy = value(key, 1) / 792f - y + offsetY * mix
            scale = w / points[end + 2]
            alpha = value(key, 3)
            labelAlpha = value(key, 4)
            if (u >= 1f) {
                dx = 0f
                dy = 0f
                scale = 1f
            }
            exposure = 0f
            if (widget || alpha <= 0f || u >= 1f) return
            // The HTML preview samples 0.85 source frames before the main pose.
            val previous = (key - .425f).coerceAtLeast(0f)
            val early = landing(value(previous, 2))
            trailX = value(previous, 0) / 360f - x + offsetX * early - dx
            trailY = value(previous, 1) / 792f - y + offsetY * early - dy
            val vx = trailX * 360f
            val vy = trailY * 792f
            exposure = ((sqrt(vx * vx + vy * vy) - 2f) / 8f).coerceIn(0f, 1f)
        }
    }
}
