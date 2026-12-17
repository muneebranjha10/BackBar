package com.backbar.crystal.xposed.apps

import com.backbar.crystal.data.source.PhotoFit
import kotlin.math.ceil

/** Coordinates are relative to the window, never to a preference row.
 * Only one crop is calculated, including when a toolbar collapses. */
internal data class WindowPhotoLayout(
    val width: Int, val height: Int, val left: Int, val top: Int, val right: Int, val bottom: Int
) {
    companion object {
        fun create(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int): WindowPhotoLayout {
            val scale = PhotoFit.cover(sourceWidth, sourceHeight, width, height)
            val w = maxOf(width, ceil(sourceWidth * scale).toInt())
            val h = maxOf(height, ceil(sourceHeight * scale).toInt())
            val x = (width - w) / 2
            val y = (height - h) / 2
            return WindowPhotoLayout(width, height, x, y, x + w, y + h)
        }

        // Restrict treatment of plain sibling views to wide, non-interactive
        // strips around the dashboard. Never cover a floating search control.
        fun edgeBand(width: Int, height: Int, y: Int, windowWidth: Int, windowHeight: Int,
                     listTop: Int, interactive: Boolean): Boolean {
            if (interactive || minOf(width,height,windowWidth,windowHeight) <= 0 ||
                width < windowWidth * .90f || height > windowHeight * .42f) return false
            val bottom = y + height
            return bottom > 0 && y < windowHeight &&
                ((bottom <= listTop + 1 && y <= windowHeight * .26f) ||
                    (y >= windowHeight * .78f && bottom >= windowHeight - 1))
        }
    }

    fun localX(x: Int, layerX: Int) = x - layerX
    fun localY(y: Int, layerY: Int) = y - layerY
}
