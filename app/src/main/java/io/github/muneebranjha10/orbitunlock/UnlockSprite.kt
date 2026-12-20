package io.github.muneebranjha10.orbitunlock

import android.graphics.Canvas
import android.graphics.RenderNode
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Short-lived hardware display list of one launcher icon. Draw the icon and
 * caption in separate bands so compound TextViews work too. No bitmaps, files,
 * screenshots, wallpaper or widget content are used.
 */
internal class UnlockSprite private constructor(
    private val node: RenderNode,
    private val width: Int,
    private val height: Int,
    private val split: Int,
    val pivotY: Float
) {
    companion object {
        private fun captionTop(view: View, offset: Int = 0, depth: Int = 0): Int? {
            if (depth > 4 || view.visibility != View.VISIBLE || view.height <= 0) return null
            if (view is TextView && !view.text.isNullOrEmpty() && view.baseline > 0) {
                val firstBaseline = view.baseline - view.scrollY
                return offset + firstBaseline + view.paint.fontMetricsInt.ascent -
                    (view.resources.displayMetrics.density * .75f).roundToInt()
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i)
                    val top = captionTop(child, offset + child.top - view.scrollY, depth + 1)
                    if (top != null && top > offset + view.height * .5f) return top
                }
            }
            return null
        }

        fun record(v: View, caption: Boolean): UnlockSprite? {
            if (!v.isHardwareAccelerated || v.width <= 0 || v.height <= 0) return null
            val node = RenderNode("Orbit tile")
            return try {
                val w = v.width
                val h = v.height
                val cut = if (caption) captionTop(v)?.takeIf { it in (h / 2)..<h }
                    ?: if (h > w * 1.06f) (h * .80f).roundToInt() else h
                else h
                val pivot = if (cut < h) ((v.paddingTop.coerceAtMost(h / 5) + cut) * .5f)
                    .coerceIn(h * .32f, h * .5f) else h * .5f
                node.setPosition(0, 0, w, h)
                val recorder = node.beginRecording(w, h)
                try {
                    v.draw(recorder)
                } finally {
                    node.endRecording()
                }
                if (!node.hasDisplayList()) return null
                UnlockSprite(node, w, h, cut, pivot)
            } catch (_: Throwable) {
                node.discardDisplayList()
                null
            }
        }
    }

    fun dispose() = node.discardDisplayList()

    private fun layer(canvas: Canvas, x: Float, y: Float, scale: Float,
                      alpha: Float, top: Int, bottom: Int) {
        if (alpha <= 0f || bottom <= top) return
        val save = canvas.save()
        try {
            canvas.translate(x, y)
            canvas.scale(scale, scale)
            canvas.translate(-width * .5f, -pivotY)
            canvas.clipRect(0, top, width, bottom)
            if (alpha < .999f) {
                canvas.saveLayerAlpha(0f, top.toFloat(), width.toFloat(), bottom.toFloat(),
                    (alpha * 255f).roundToInt().coerceIn(0, 255))
            }
            canvas.drawRenderNode(node)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun draw(canvas: Canvas, pose: UnlockFlight.Pose, x: Float, y: Float,
             screenW: Float, screenH: Float, originalAlpha: Float) {
        if (pose.alpha <= 0f) return
        val a = pose.alpha * originalAlpha
        val blur = pose.exposure
        if (blur > 0f) {
            val tx = pose.trailX * screenW
            val ty = pose.trailY * screenH
            layer(canvas, x + tx, y + ty, pose.scale * .965f, a * blur * .27f, 0, split)
            layer(canvas, x + tx * .5f, y + ty * .5f, pose.scale * .982f, a * blur * .39f, 0, split)
        }
        layer(canvas, x, y, pose.scale, a * (1f - .20f * blur), 0, split)
        // When the text has settled within a pixel, hold its native position.
        // Keep the text out of every trailing pass.
        val settle = pose.labelAlpha == 1f && pose.scale >= .985f &&
            kotlin.math.abs(pose.dx * screenW) < 1f && kotlin.math.abs(pose.dy * screenH) < 1f
        val labelX = if (settle) x - pose.dx * screenW else x
        val labelY = if (settle) y - pose.dy * screenH else y
        val labelScale = if (settle) 1f else pose.scale
        layer(canvas, labelX, labelY, labelScale, originalAlpha * pose.labelAlpha, split, height)
    }
}
