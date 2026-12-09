package com.backbar.crystal.ui.components

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.animation.OvershootInterpolator

/**
 * Adapted from the supplied FaceIdAnimation/FaceGlyph.java.
 * The original 172-unit coordinates, widths, phase windows and overshoot are retained.
 */
internal class FaceAuthGlyph {
    private val face = Path()
    private val eyes = Path()
    private val mouth = Path()
    private val check = Path()
    private val segment = Path()
    private val measure = PathMeasure()
    private val overshoot = OvershootInterpolator(1.7f)
    private val mint = 0xFFA2F1A1.toInt()
    private val green = 0xFF34C759.toInt()
    private fun stroke(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = width
        color = mint
    }
    private val outline = stroke(13f)
    private val eye = stroke(13f)
    private val lower = stroke(9.6f)
    private val tick = stroke(14.5f)
    init {
        for (right in listOf(false, true)) for (bottom in listOf(false, true)) {
            val x = if (right) 164.95f else 7.05f
            face.moveTo(x, if (bottom) 116.15f else 55.85f)
            face.cubicTo(x, if (bottom) 148.35f else 23.65f,
                if (right) 148.35f else 23.65f, if (bottom) 164.95f else 7.05f,
                if (right) 116.15f else 55.85f, if (bottom) 164.95f else 7.05f)
        }
        eyes.addPath(face)
        eyes.moveTo(55.98f,61.53f); eyes.lineTo(55.98f,80.45f)
        eyes.moveTo(116.020004f,61.53f); eyes.lineTo(116.020004f,80.45f)
        mouth.moveTo(86f,61.49f); mouth.lineTo(86f,91.72f)
        mouth.cubicTo(86f,97.85f,80.75f,99.56f,75.06f,99.56f)
        mouth.moveTo(61.64f,118.8f)
        mouth.cubicTo(78.31f,132.6f,93.69f,132.6f,110.36f,118.8f)
        check.moveTo(24.5f,89f); check.lineTo(69.5f,134f); check.lineTo(147.5f,38f)
        measure.setPath(check,false)
    }
    private fun range(p: Float, a: Float, b: Float) = ((p-a)/(b-a)).coerceIn(0f,1f)
    private fun smooth(x: Float) = x*x*(3f-2f*x)
    fun draw(canvas: Canvas, progress: Float) {
        val p = progress.coerceIn(0f,1f)
        if (p == 0f) {
            outline.alpha=255; lower.alpha=255
            canvas.drawPath(eyes,outline); canvas.drawPath(mouth,lower)
            return
        }
        val f = 1f-smooth(range(p,.22f,.64f))
        if (f>.003f) {
            val scale = 1f-smooth(range(p,0f,.6f))*.2f
            eye.alpha=(255*f).toInt()
            val saved=canvas.save()
            canvas.scale(scale,scale,86f,86f); canvas.drawPath(face,eye)
            canvas.restoreToCount(saved)
        }
        val e=1f-smooth(range(p,.14f,.36f))
        if(e>.003f) {
            val t=smooth(range(p,0f,.36f))
            val half=(1f-t)*9.46f
            val y=7.505001f*t+70.99f
            val x1=15.01f*t+55.98f
            val x2=116.020004f-t*15.010002f
            eye.alpha=(255*e).toInt()
            canvas.drawLine(x1,y-half,x1,y+half,eye)
            canvas.drawLine(x2,y-half,x2,y+half,eye)
        }
        val m=1f-smooth(range(p,.04f,.34f))
        if(m>.003f) {
            val scale=1f-smooth(range(p,0f,.36f))*.5f
            lower.alpha=(255*m).toInt()
            val saved=canvas.save()
            canvas.scale(scale,scale,86f,86f); canvas.drawPath(mouth,lower)
            canvas.restoreToCount(saved)
        }
        if(p>.26f) {
            val amount=smooth(range(p,.26f,.8f))
            val c=range(p,.26f,.8f)
            fun mix(a:Int,b:Int)=(a+(b-a)*c).toInt()
            tick.color=Color.rgb(mix(Color.red(mint),Color.red(green)),mix(Color.green(mint),Color.green(green)),mix(Color.blue(mint),Color.blue(green)))
            tick.alpha=(255*range(p,.26f,.41f)).toInt()
            val scale=.6f+.4f*overshoot.getInterpolation(range(p,.26f,1f))
            segment.rewind()
            measure.getSegment(0f,measure.length*amount,segment,true)
            val saved=canvas.save()
            canvas.rotate(-5f,86f,86f); canvas.scale(scale,scale,86f,86f)
            canvas.drawPath(segment,tick)
            canvas.restoreToCount(saved)
        }
    }
}
