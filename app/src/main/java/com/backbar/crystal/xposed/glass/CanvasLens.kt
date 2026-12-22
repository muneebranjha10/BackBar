package com.backbar.crystal.xposed.glass

import android.graphics.*

/**
 * Texture fallback when an OEM rejects RuntimeShader. All texture input still
 * comes from an eligible lock wallpaper. No window buffers or view snapshots.
 */
internal class CanvasLens {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var bitmap: Bitmap? = null
    private var texture: BitmapShader? = null

    fun clear() {
        bitmap = null
        texture = null
        paint.shader = null
    }

    private fun bind(c: Canvas, f: BackdropFrame): BitmapShader? {
        val b = f.bitmap
        if (b.isRecycled || f.screenRect.isEmpty ||
            (!c.isHardwareAccelerated && b.config == Bitmap.Config.HARDWARE)) return null
        return texture?.takeIf { b === bitmap } ?: BitmapShader(
            b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP
        ).also {
            bitmap = b
            texture = it
            paint.shader = it
        }
    }

    private fun place(f: BackdropFrame, x: Float, y: Float) {
        matrix.setScale(f.screenRect.width().toFloat()/f.bitmap.width,
            f.screenRect.height().toFloat()/f.bitmap.height)
        matrix.postTranslate(f.screenRect.left-x,f.screenRect.top-y)
    }

    // Successive thin annuli approximate the steep refraction near the rim.
    // The center is a single sample. Each band has its own immutable draw state.
    fun key(c: Canvas, f: BackdropFrame, x: Float, y: Float, radius: Float, light: Float,
            opacity: Float, frost: Boolean = false): Boolean {
        val s = bind(c,f) ?: return false
        if (radius < 2f) return false
        paint.alpha = (opacity*222).toInt().coerceIn(0,255)
        if (frost) {
            // One continuous image when a runtime shader is unavailable.
            place(f,x,y)
            val scale = 1.06f + .06f * light
            matrix.postScale(scale,scale,radius,radius)
            s.setLocalMatrix(matrix)
            paint.style = Paint.Style.FILL
            c.drawCircle(radius,radius,radius,paint)
            return true
        }
        val step = .35f*radius/9f
        for (i in 0..9) {
            val scale = GlassFallback.circleScale(i/9f,light)
            place(f,x,y)
            matrix.postScale(scale,scale,radius,radius)
            s.setLocalMatrix(matrix)
            if (i==9) {
                paint.style = Paint.Style.FILL
                c.drawCircle(radius,radius,radius-step*9+.5f,paint)
            } else {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = step+.65f
                c.drawCircle(radius,radius,radius-step*(i+.5f),paint)
            }
        }
        return true
    }

    fun edge(c: Canvas, f: BackdropFrame, path: Path, x: Float, y: Float, density: Float,
             opacity: Float): Boolean {
        val s = bind(c,f) ?: return false
        val save = c.save()
        try {
            c.clipPath(path)
            paint.style = Paint.Style.STROKE
            for (i in 0..4) {
                val t = (i+1)/5f
                place(f,x,y)
                matrix.postTranslate(0f,15f*density*t*t)
                s.setLocalMatrix(matrix)
                paint.alpha = (opacity*(48+64*t)).toInt().coerceIn(0,255)
                paint.strokeWidth = (60-11*i)*density
                c.drawPath(path,paint)
            }
        } finally { c.restoreToCount(save) }
        return true
    }
}
