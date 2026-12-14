package com.backbar.crystal.xposed.navbar

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.pow

/** Matched to the lens's |x|^3 + |y|^3 = r^3 corner. */
internal object SwipeCornerProfile {
    // Parameterize by x on the first half, then swap axes for the
    // second half. The analytic slope flattens at the straight sides.
    // 32 segments per half keeps the sampled curve sub-pixel at phone scale.
    private val points = FloatArray(130).apply {
        val diagonal = .5.pow(1.0 / 3.0)
        for (i in 0..32) {
            val x = diagonal * i / 32.0
            val y = (1.0 - x*x*x).coerceAtLeast(0.0).pow(1.0/3.0)
            this[i*2] = x.toFloat()
            this[i*2+1] = y.toFloat()
            val j = 64-i
            this[j*2] = y.toFloat()
            this[j*2+1] = x.toFloat()
        }
    }

    fun path(out: Path, rect: RectF, radius: Float) {
        out.reset()
        out.fillType = Path.FillType.WINDING
        val r = radius.coerceIn(0f, minOf(rect.width(), rect.height()).coerceAtLeast(0f)/2f)
        if (r <= 0f) {
            out.addRect(rect, Path.Direction.CW)
            return
        }
        val l = rect.left; val t = rect.top; val rr = rect.right; val b = rect.bottom
        out.moveTo(l+r, t)
        out.lineTo(rr-r, t)
        // Top-right: (0,-r) -> (r,0)
        for (i in 1..64) out.lineTo(rr-r+points[i*2]*r, t+r-points[i*2+1]*r)
        out.lineTo(rr, b-r)
        // Bottom-right: (r,0) -> (0,r)
        for (i in 1..64) out.lineTo(rr-r+points[i*2+1]*r, b-r+points[i*2]*r)
        out.lineTo(l+r, b)
        // Bottom-left: (0,r) -> (-r,0)
        for (i in 1..64) out.lineTo(l+r-points[i*2]*r, b-r+points[i*2+1]*r)
        out.lineTo(l, t+r)
        // Top-left: (-r,0) -> (0,-r)
        for (i in 1..64) out.lineTo(l+r-points[i*2+1]*r, t+r-points[i*2]*r)
        out.close()
    }
}
