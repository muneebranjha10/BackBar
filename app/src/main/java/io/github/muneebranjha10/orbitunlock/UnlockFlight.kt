package io.github.muneebranjha10.orbitunlock

import io.github.muneebranjha10.orbitunlock.UnlockTracks.LAST
import io.github.muneebranjha10.orbitunlock.UnlockTracks.STRIDE
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One linear clock for the entire unlock, independent of display refresh rate. */
internal object UnlockFlight {
    enum class Kind { DOCK, ICON, WIDGET, INDICATOR, BAR }

    const val DEFAULT_MS = 650
    const val MIN_MS = 350
    const val MAX_MS = 1000
    const val STEP_MS = 50

    fun duration(value: Float): Long {
        val safe = if (value.isFinite()) value else DEFAULT_MS.toFloat()
        return safe.coerceIn(MIN_MS.toFloat(), MAX_MS.toFloat()).roundToInt().toLong()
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
               rowFromBottom: Int, rows: Int, dockSlot: Int = -1) {
        private val dense = kind == Kind.ICON && rows > 4
        private val rank = (rowFromBottom.toFloat() / (rows-1).coerceAtLeast(1)).coerceIn(0f,1f)
        private val denseRow = (rank*3f).roundToInt()
        private val shift = if (dense) (rank*3f-denseRow)*19f/160f else 0f
        private val widget = kind == Kind.WIDGET
        private val points: FloatArray
        private val end = LAST * STRIDE
        private val offsetX: Float
        private val offsetY: Float
        private val widthRange: Float

        init {
            val exactColumn = when {
                kind == Kind.DOCK && dockSlot in 0..3 -> dockSlot.toFloat()
                widget -> ((x * 360f - 98f) / 165f).coerceIn(0f, 1f)
                x * 360f < 139f -> ((x * 360f - 55f) / 84f).coerceAtLeast(0f)
                x * 360f < 224f -> 1f + (x * 360f - 139f) / 85f
                else -> (2f + (x * 360f - 224f) / 85f).coerceAtMost(3f)
            }
            // A small inset difference on four-column layouts should not mix
            // two independent entry times and reveal a faint icon too soon.
            val nearest = exactColumn.roundToInt().toFloat()
            val col = if (kotlin.math.abs(exactColumn - nearest) < .14f) nearest else exactColumn
            val row = when (kind) {
                Kind.WIDGET -> 5f
                Kind.ICON -> if (dense) 1f + denseRow else 1f + 3f*rank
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

        fun sample(fraction: Float, motionTrails: Boolean = true) {
            val raw = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 1f
            if (kind == Kind.BAR) {
                val t = smooth((raw-.35f)/.30f)
                alpha = t
                scale = .94f+.06f*t
                dy = .018f*(1f-t)
                return
            }
            // Time-shift a single trajectory per extra row instead of mixing
            // two icons that are at different stages of their entrance.
            val u = (raw - shift*(1f-smooth((raw-.72f)/.28f))).coerceIn(0f,1f)
            if (kind == Kind.INDICATOR) {
                alpha = smooth((u * 160f - 1f) / 8f)
                return
            }
            val key = u * LAST
            val w = value(key, 2)
            val mix = landing(w)
            dx = value(key, 0) / 360f - x + offsetX * mix
            dy = if (dense) y * (value(key,1)/points[end+1]-1f)
                else value(key, 1) / 792f - y + offsetY * mix
            scale = w / points[end + 2]
            alpha = value(key, 3)
            labelAlpha = value(key, 4)
            if (u >= 1f) {
                dx = 0f
                dy = 0f
                scale = 1f
            }
            exposure = 0f
            if (!motionTrails || widget || alpha <= 0f || u >= 1f) return
            // The visible trailing edge spans about two source frames in
            // the fast part of the drop. Keep the exposed area off captions.
            val previous = (key - .95f).coerceAtLeast(0f)
            val early = landing(value(previous, 2))
            trailX = value(previous, 0) / 360f - x + offsetX * early - dx
            trailY = if (dense) y * (value(previous,1)/points[end+1]-1f) - dy
                else value(previous, 1) / 792f - y + offsetY * early - dy
            val vx = trailX * 360f
            val vy = trailY * 792f
            exposure = ((sqrt(vx * vx + vy * vy) - 3.8f) / 13f).coerceIn(0f, 1f)
        }
    }
}
