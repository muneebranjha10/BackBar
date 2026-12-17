package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import com.backbar.crystal.xposed.report.HookReporter
import kotlin.math.roundToInt

/** Entire number-key material. Draw behind the system's digit, with no
 * second stock disk, duplicated ripple, touch handler or input overlay. */
internal class PinGlassKey(
    private val owner: View, private val optics: LockGlass, private val deleting: Boolean
) : Drawable() {
    private val sweep = Matrix()
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var glow = 0f
    private var opacity = 255
    private var reported = false
    private var radius = 0f
    private var flash = false

    override fun isStateful() = !deleting
    override fun onStateChange(state: IntArray): Boolean {
        // Latch a visual pulse if DOWN and UP fit between adjacent draws.
        if (deleting || !state.contains(android.R.attr.state_pressed)) return false
        flash = true
        invalidateSelf()
        return true
    }

    fun consumeFlash(): Boolean {
        val pending = flash
        flash = false
        return pending
    }

    override fun onBoundsChange(bounds: Rect) {
        val d = minOf(bounds.width(), bounds.height()).toFloat()
        rim.strokeWidth = (d * (3.2f / 203f)).coerceAtLeast(1f)
        radius = d * if (deleting) .36f else .5f
        if (radius <= 0f) return
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        body.shader = RadialGradient(x, y, radius,
            intArrayOf(0xFF39434F.toInt(), 0xFF404B57.toInt(), 0xFF53616F.toInt(), 0xFF81909E.toInt(), 0xFF566675.toInt()),
            floatArrayOf(0f, .58f, .84f, .966f, 1f), Shader.TileMode.CLAMP)
        halo.shader = RadialGradient(x, y, radius,
            intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x07FFFFFF, 0x22FFFFFF, 0x04FFFFFF),
            floatArrayOf(0f, .55f, .78f, .94f, 1f), Shader.TileMode.CLAMP)
        sheen.shader = LinearGradient(x-radius*.55f, y-radius, x+radius*.48f, y+radius,
            intArrayOf(0x20FFFFFF, 0x08FFFFFF, 0x00FFFFFF, 0x04FFFFFF, 0x18FFFFFF),
            floatArrayOf(0f, .17f, .38f, .78f, 1f), Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(x-radius, y-radius*.92f, x+radius*.24f, y+radius*1.08f,
            intArrayOf(0x55FFFFFF, 0x89FFFFFF.toInt(), 0x46FFFFFF, 0x35FFFFFF, 0x72FFFFFF),
            floatArrayOf(0f, .14f, .35f, .68f, 1f), Shader.TileMode.CLAMP)
        light.color = 0xFFFFFDF5.toInt()
    }

    fun illuminate(value: Float) {
        if (glow == value) return
        glow = value.coerceIn(0f,1f)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (radius < 1f || opacity <= 0 || deleting && glow <= 0f) return
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        if (!deleting) {
            // Use the fixed material only as fallback when the wallpaper
            // cannot be sampled. A valid blurred texture supplies the actual key color.
            if (opacity != 255 || !optics.key(canvas, owner, cx, cy, radius, glow)) {
                body.alpha = opacity
                canvas.drawCircle(cx, cy, radius, body)
            }
            halo.alpha = (opacity * (.64f + .36f * glow)).roundToInt()
            canvas.drawCircle(cx, cy, radius, halo)
            sweep.setTranslate(glow * radius * .34f, -glow * radius * .12f)
            sheen.shader?.setLocalMatrix(sweep)
            sheen.alpha = opacity
            canvas.drawCircle(cx, cy, radius, sheen)
        }
        if (glow > 0f) {
            light.alpha = (opacity * glow * (if (deleting) 66f else 90f) / 255f).roundToInt()
            canvas.drawCircle(cx, cy, radius, light)
        }
        sweep.setTranslate(glow * radius * .17f, 0f)
        rim.shader?.setLocalMatrix(sweep)
        rim.alpha = if (deleting) (opacity * glow).roundToInt() else opacity
        canvas.drawCircle(cx, cy, radius - rim.strokeWidth*.5f, rim)
        if (!reported && !deleting) {
            reported = true
            HookReporter.pinSurfaceDrawn()
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0,255); invalidateSelf() }
    override fun getAlpha() = opacity
    override fun setColorFilter(filter: ColorFilter?) { body.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
