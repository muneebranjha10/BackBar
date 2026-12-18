package com.backbar.crystal.xposed.bixby

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.accessibility.AccessibilityManager
import com.backbar.crystal.assistant.ReplyRows
import kotlin.math.ceil

/**
 * Measure row spacing from the result view's own paint only. No window capture,
 * OCR, page scripts, accessibility service or saved reply. Discard pixels
 * immediately. If software drawing is unavailable keep the live full card.
 */
internal class ReplyProbe(private val area: View) {
    data class Lines(val first: Float, val end: Float)
    private var next = 0L
    private var attempts = 0
    private var width = -1
    private var height = -1
    private val accessibility = area.context.getSystemService(AccessibilityManager::class.java)
    var expanded = false
    private var measured: Lines? = null
    val lines get() = measured?.takeIf {
        !expanded && area.width == width && area.height == height
    }

    fun reset() {
        next = 0L
        attempts = 0
        measured = null
        expanded = false
    }

    fun measure(now: Long, streaming: Boolean) {
        if (expanded || area.width <= 0 || area.height <= 0) return
        if (accessibility?.isTouchExplorationEnabled == true ||
            area.canScrollVertically(1) || area.canScrollVertically(-1)) {
            measured = null
            return
        }
        if (now < next && area.width == width && area.height == height) return
        width = area.width
        height = area.height
        // Keep glyph and icon measurements at the same scale on wide cards.
        val short = minOf(area.rootView.width,area.rootView.height).coerceAtLeast(1)
        val scale = ReplyRows.WIDTH.toFloat()/minOf(width,short)
        val w = maxOf(ReplyRows.WIDTH,ceil(width*scale).toInt())
        val h = ceil(height*scale).toInt()
        attempts++
        next = now + if (attempts <= 2) 135L else if (streaming) 320L else 1200L
        measured = if (h !in 52..300 || w > 960) null else runCatching {
            val image = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            val pixels = IntArray(w*h)
            try {
                val canvas = Canvas(image)
                canvas.scale(scale,scale)
                area.draw(canvas)
                image.getPixels(pixels,0,w,0,0,w,h)
                ReplyRows.find(pixels,h,w)?.let { Lines(it.top/scale,it.bottom/scale) }
            } finally {
                pixels.fill(0)
                image.eraseColor(0)
                image.recycle()
            }
        }.getOrNull()
    }
}
