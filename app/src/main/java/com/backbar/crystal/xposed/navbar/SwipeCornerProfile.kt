package com.backbar.crystal.xposed.navbar

import android.graphics.Path
import android.graphics.RectF

/**
 * A real circular rounded rectangle, not a cubic superellipse.
 * Keep the mask and shader signed-distance contour identical.
 * Android's conic arcs avoid the faceting of a sampled corner polygon.
 */
internal object SwipeCornerProfile {
    fun path(out: Path, rect: RectF, radius: Float) {
        out.rewind()
        out.fillType = Path.FillType.WINDING
        val r = radius.coerceIn(0f, minOf(rect.width(), rect.height()).coerceAtLeast(0f) / 2f)
        if (r <= 0f) out.addRect(rect, Path.Direction.CW)
        else out.addRoundRect(rect, r, r, Path.Direction.CW)
    }
}
