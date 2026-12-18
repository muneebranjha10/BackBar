package com.backbar.crystal.xposed.systemui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame

/**
 * A single wallpaper material per host. The PIN lens uses only the aligned wallpaper texture.
 * Never sample the window, notification content or any keypad view.
 */
internal class LockGlass {
    private val location = IntArray(2)
    private val shape = Path()
    private var source: Bitmap? = null
    private var texture: BitmapShader? = null
    private val transform = Matrix()
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lens: android.graphics.RuntimeShader? = null
    var lensDrawn = false
        private set
    private var lensRetryAt = 0L
    private var textureRetryAt = 0L

    fun release() {
        lensRetryAt = 0L
        textureRetryAt = 0L
        lens = null
        texture = null
        source = null
        surface.shader = null
    }

    /** The material stays behind the number. Only the wallpaper supplies pixels. */
    fun key(canvas: Canvas, key: View, cx: Float, cy: Float, r: Float, light: Float, ios: Boolean = false) {
        lensDrawn = false
        if (android.os.SystemClock.uptimeMillis() < textureRetryAt || !canvas.isHardwareAccelerated || r <= 0f) return
        val save = canvas.save()
        try {
            val frame = IosNotificationCards.lockFrame(key) ?: return
            key.getLocationOnScreen(location)
            val x = location[0] + cx - r
            val y = location[1] + cy - r
            val size = 2f * r
            if (!inside(frame, x, y, size, size)) return
            canvas.translate(cx - r, cy - r)
            shape.rewind()
            shape.addCircle(r, r, r, Path.Direction.CW)
            // A single circular mask prevents the square lens corners and
            // an extra inner ring from showing through on high contrast photos.
            transmit(canvas, shape, frame, x, y, size, size,
                if (ios) .93f else .72f,
                key.resources.displayMetrics.density, if (ios) light else light*.72f)
        } catch (_: Throwable) {
            release()
            textureRetryAt = android.os.SystemClock.uptimeMillis() + 750L
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun transmit(canvas: Canvas, path: Path, frame: BackdropFrame, x: Float, y: Float,
             width: Float, height: Float, opacity: Float,
             density: Float = 0f, press: Float = 0f) {
        if (android.os.SystemClock.uptimeMillis() < textureRetryAt || !canvas.isHardwareAccelerated || !inside(frame, x, y, width, height)) return
        try {
            val image = texture?.takeIf { source === frame.bitmap } ?: BitmapShader(
                frame.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP
            ).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }.also {
                source = frame.bitmap
                texture = it
            }
            transform.setScale(frame.screenRect.width().toFloat() / frame.bitmap.width,
                frame.screenRect.height().toFloat() / frame.bitmap.height)
            transform.postTranslate(frame.screenRect.left - x, frame.screenRect.top - y)
            image.setLocalMatrix(transform)
            if (density > 0f && android.os.SystemClock.uptimeMillis() >= lensRetryAt) {
                try {
                    val shader = lens ?: IosPinLens.make().also { lens = it }
                    shader.setInputShader("content", image)
                    shader.setFloatUniform("radius", width * .5f)
                    shader.setFloatUniform("density", density)
                    shader.setFloatUniform("press", press)
                    surface.shader = shader
                    surface.alpha = (opacity * 255f).toInt().coerceIn(0, 255)
                    canvas.drawPath(path, surface)
                    lensDrawn = true
                    return
                } catch (_: Throwable) {
                    lensRetryAt = android.os.SystemClock.uptimeMillis() + 1750L
                    lens = null
                }
            }
            surface.shader = image
            surface.alpha = (255f * (if (density > 0f) .3f else opacity)).toInt().coerceIn(0, 255)
            canvas.drawPath(path, surface)
        } catch (_: Throwable) {
            release()
            textureRetryAt = android.os.SystemClock.uptimeMillis() + 750L
        }
    }

    private fun inside(frame: BackdropFrame, x: Float, y: Float, w: Float, h: Float) =
        !frame.bitmap.isRecycled && !frame.screenRect.isEmpty && x >= frame.screenRect.left &&
            y >= frame.screenRect.top && x + w <= frame.screenRect.right && y + h <= frame.screenRect.bottom
}
