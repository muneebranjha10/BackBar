package com.backbar.crystal.xposed.notifications

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import com.backbar.crystal.xposed.hook.Guard

/**
 * Canvas translation of the top/bottom lighting in ionic-theme-ios27
 * src/styles/utils/_glass.scss (MIT, 3d03ef2). Kyant's directional highlight
 * sits on top of the refracted edge, so it also works without a backdrop.
 */
internal class GlassNotificationCard {
    val bounds = RectF()
    val path = Path()
    private val insetRim = Path()
    val radii = FloatArray(4)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweep = Matrix()
    private val crystal = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var density = 0f

    fun geometry(left: Float, top: Float, width: Float, height: Float, radius: Float, d: Float) {
        val changed = bounds.width() != width || bounds.height() != height || radii[0] != radius || density != d
        bounds.set(left, top, left + width, top + height)
        if (!changed) return
        density = d
        radii.fill(radius)
        path.rewind()
        path.addRoundRect(0f, 0f, width, height, radius, radius, Path.Direction.CW)
        // A real inset bevel remains legible when the Canvas clips to the
        // outside outline or no sampled wallpaper is available.
        val inset = minOf(maxOf(1f, .48f * d), width * .22f, height * .22f)
        val inner = (radius - inset).coerceAtLeast(0f)
        insetRim.rewind()
        insetRim.addRoundRect(inset, inset, width - inset, height - inset, inner, inner, Path.Direction.CW)
        val bevel = minOf(.25f, 6f * d / height)
        fill.shader = LinearGradient(0f, 0f, 0f, height,
            intArrayOf(0x26FFFFFF, 0x0DFFFFFF, 0x05FFFFFF, 0x0A000000, 0x06FFFFFF, 0x24FFFFFF),
            floatArrayOf(0f, bevel / 6f, bevel, .54f, 1f - bevel, 1f), Shader.TileMode.CLAMP)
        crystal.shader = LinearGradient(0f, 0f, 0f, height,
            intArrayOf(0x63FFFFFF, 0x24FFFFFF, 0x120E1B30, 0x20102038, 0x19DFFFFF, 0x52FFFFFF),
            floatArrayOf(0f, bevel * .4f, bevel, .64f, 1f - bevel, 1f), Shader.TileMode.CLAMP)
        // One clipped highlight fades out through the middle of the edge.
        glint.strokeWidth = maxOf(1.5f, .83f * d)
        glint.shader = LinearGradient(0f, 0f, width, height,
            intArrayOf(0xC4FFFFFF.toInt(), 0x46FFFFFF, 0x0EFFFFFF, 0x20FFFFFF, 0x96EDFFFF.toInt()),
            floatArrayOf(0f, .16f, .39f, .79f, 1f), Shader.TileMode.CLAMP)
        // Soft angled reflection remains available without the wallpaper lens.
        sheen.shader = LinearGradient(0f, 0f, width * .84f, height * .72f,
            intArrayOf(0x00FFFFFF, 0x29FFFFFF, 0x06FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, .26f, .62f, 1f), Shader.TileMode.CLAMP)
        rim.strokeWidth = maxOf(1f, .75f * d)
        rim.shader = LinearGradient(0f, 0f, 0f, height,
            intArrayOf(0x55FFFFFF, 0x06FFFFFF, 0x06000000, 0x48FFFFFF),
            floatArrayOf(0f, .35f, .65f, 1f), Shader.TileMode.CLAMP)
    }

    /** Consistent translucent fill even when the wallpaper texture is unavailable. */
    fun crystal(c: Canvas, alpha: Int, tilt: Float = 0f) {
        crystal.alpha = alpha
        c.drawPath(path, crystal)
        sweep.setTranslate(tilt.coerceIn(-.5f, .5f) * bounds.width() * .72f, 0f)
        sheen.shader?.setLocalMatrix(sweep)
        sheen.alpha = alpha * 4 / 5
        c.drawPath(path, sheen)
        glint.alpha = alpha
        c.drawPath(insetRim, glint)
    }

    fun draw(c: Canvas, alpha: Int) {
        fill.alpha = alpha
        c.drawPath(path, fill)
    }

    fun reflect(c: Canvas, alpha: Int, tilt: Float = 0f, locked: Boolean = false) {
        if (locked) {
            sweep.setTranslate(tilt.coerceIn(-.5f, .5f) * bounds.width() * .88f, 0f)
            sheen.shader?.setLocalMatrix(sweep)
            sheen.alpha = alpha
            c.drawPath(path, sheen)
        }
        rim.alpha = alpha
        c.drawPath(path, rim)
        if (rejected || !c.isHardwareAccelerated) return
        try {
            val shader = highlight ?: RuntimeShader(DefaultHighlightShaderString).also {
                it.setColorUniform("color", Color.WHITE)
                it.setFloatUniform("falloff", 1.35f)
                highlight = it
            }
            shader.setFloatUniform("size", bounds.width(), bounds.height())
            shader.setFloatUniform("cornerRadii", radii)
            shader.setFloatUniform("angle", .7853982f + tilt.coerceIn(-.5f, .5f))
            specular.shader = shader
            specular.strokeWidth = rim.strokeWidth
            specular.alpha = (alpha * (if (locked) .90f else .44f)).toInt()
            c.drawPath(path, specular)
        } catch (failure: Throwable) {
            rejected = true
            highlight = null
            specular.shader = null
            Guard.fail("GlassNotificationCard.highlight", failure)
        }
    }

    private companion object {
        // Both hosts draw on their own process's main thread.
        var rejected = false
        var highlight: RuntimeShader? = null
        val specular = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    }
}
