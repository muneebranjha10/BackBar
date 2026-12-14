package com.backbar.crystal.xposed.navbar

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

/**
 * Regular face_id glyph reconstructed from Dynamic Motion 2.5.1 classes.dex:
 * o.c90 constructor / ll() corner path / lo() stroke paint.
 * Reference viewport = 172 x 172. Preserve its original cubic control points.
 * This class intentionally contains no fake success/checkmark state.
 */
internal class ReferenceFaceGlyph {
    private val corners = Path()
    private val features = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 13f
        color = Color.WHITE
    }

    init {
        for (right in listOf(false, true)) {
            for (bottom in listOf(false, true)) {
                val x = if (right) 164.95f else 7.05f
                val y = if (bottom) 164.95f else 7.05f
                val endX = if (right) 116.15f else 55.85f
                val endY = if (bottom) 116.15f else 55.85f
                val controlX = if (right) 148.35f else 23.65f
                val controlY = if (bottom) 148.35f else 23.65f
                corners.moveTo(x, endY)
                corners.cubicTo(x, controlY, controlX, y, endX, y)
            }
        }
        features.moveTo(55.98f, 61.53f)
        features.lineTo(55.98f, 80.45f)
        features.moveTo(116.02f, 61.53f)
        features.lineTo(116.02f, 80.45f)
        features.moveTo(86f, 61.49f)
        features.lineTo(86f, 91.72f)
        features.cubicTo(86f, 97.85f, 80.75f, 99.56f, 75.06f, 99.56f)
        features.moveTo(61.64f, 118.8f)
        features.cubicTo(78.31f, 132.6f, 93.69f, 132.6f, 110.36f, 118.8f)
    }

    fun draw(canvas: Canvas, centerX: Float, centerY: Float, sizePx: Float, alpha: Int, breath: Float) {
        if (sizePx <= 0f || alpha <= 0) return
        val scale = sizePx / 172f * breath
        val saved = canvas.save()
        try {
            canvas.translate(centerX, centerY)
            canvas.scale(scale, scale)
            canvas.translate(-86f, -86f)
            paint.alpha = alpha.coerceIn(0, 255)
            canvas.drawPath(corners, paint)
            canvas.drawPath(features, paint)
        } finally { canvas.restoreToCount(saved) }
    }
}
