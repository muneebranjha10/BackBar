package com.backbar.crystal.xposed.apps

import com.backbar.crystal.data.source.PhotoFit
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Coordinates are relative to the window, never to a preference row.
 * Only one crop is calculated, including when a toolbar collapses. */
internal data class WindowPhotoLayout(
    val width: Int, val height: Int, val left: Int, val top: Int, val right: Int, val bottom: Int
) {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    companion object {
        fun create(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int): WindowPhotoLayout {
            val scale = PhotoFit.cover(sourceWidth, sourceHeight, width, height)
            val w = maxOf(width, ceil(sourceWidth * scale).toInt())
            val h = maxOf(height, ceil(sourceHeight * scale).toInt())
            val x = (width - w) / 2
            val y = (height - h) / 2
            return WindowPhotoLayout(width, height, x, y, x + w, y + h)
        }

        // Only siblings of the supported dashboard's ancestry can reach
        // this check. Identify decorative inset fillers by their edges, not
        // just their width; half-width columns and floating controls stay native.
        fun edgeBand(box: Box, list: Box, windowWidth: Int, windowHeight: Int,
                     density: Float, interactive: Boolean, empty: Boolean): Boolean {
            if (interactive || !density.isFinite() || density <= 0f ||
                minOf(box.width, box.height, list.width, list.height, windowWidth, windowHeight) <= 0 ||
                box.right <= 0 || box.left >= windowWidth || box.bottom <= 0 || box.top >= windowHeight)
                return false
            val tolerance = (12f * density).roundToInt().coerceAtLeast(1)
            val wide = box.width >= windowWidth * .90f &&
                box.left <= tolerance && box.right >= windowWidth - tolerance
            if (wide && box.height <= windowHeight * .42f) {
                val top = box.bottom <= list.top + tolerance && box.top <= windowHeight * .26f
                val bottom = box.top >= maxOf(list.bottom - tolerance, (windowHeight * .78f).toInt()) &&
                    box.bottom >= windowHeight - tolerance
                if (top || bottom) return true
            }
            // A narrow left/right gutter is not an entire secondary pane.
            // Require no child views and no overlap beyond the list edge.
            if (!empty || box.width > windowWidth * .18f) return false
            val overlap = minOf(box.bottom, list.bottom) - maxOf(box.top, list.top)
            if (overlap < minOf(list.height, (windowHeight * .20f).toInt())) return false
            return (box.left <= tolerance && box.right <= list.left + 1) ||
                (box.right >= windowWidth - tolerance && box.left >= list.right - 1)
        }
    }

    fun localX(x: Int, layerX: Int) = x - layerX
    fun localY(y: Int, layerY: Int) = y - layerY
}
