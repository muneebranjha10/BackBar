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
import com.backbar.crystal.xposed.glass.BackdropV2Lens

/**
 * A single wallpaper material per host. The existing Kyant lens bends the
 * rim. The center samples the aligned wallpaper once without a frost filter.
 * Never sample the window, notification content or any keypad view.
 */
internal class LockGlass {
    private val location = IntArray(2)
    private val shape = Path()
    private val radii = FloatArray(4)
    private var lens: BackdropV2Lens? = null
    private var source: Bitmap? = null
    private var texture: BitmapShader? = null
    private val transform = Matrix()
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
    private var unavailable = false
    private var noTexture = false

    fun release() {
        lens = null
        texture = null
        source = null
        surface.shader = null
    }

    /** Both layers are behind the number. Only the wallpaper supplies pixels. */
    fun key(canvas: Canvas, key: View, cx: Float, cy: Float, r: Float, light: Float) {
        if (unavailable || !canvas.isHardwareAccelerated || r <= 0f) return
        val save = canvas.save()
        try {
            val frame = IosNotificationCards.lockFrame(key) ?: return
            key.getLocationOnScreen(location)
            val x = location[0] + cx - r
            val y = location[1] + cy - r
            val size = 2f * r
            if (!inside(frame, x, y, size, size)) return
            radii.fill(r)
            canvas.translate(cx - r, cy - r)
            shape.rewind()
            shape.addCircle(r, r, r, Path.Direction.CW)
            transmit(canvas, shape, frame, x, y, size, size, CrystalLight.KEY)
            val optics = lens ?: BackdropV2Lens().also { lens = it }
            // The continuous mode has its own curved signed-distance mask.
            optics.draw(canvas, shape, frame, x, y, size, size, radii,
                r * (.34f + .08f * light), r * (.18f + .05f * light),
                continuousEdge = true, fast = true, opacity = .32f - .15f * light,
                dispersionOverride = .41f, clearCover = true)
        } catch (_: Throwable) {
            unavailable = true
            release()
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun transmit(canvas: Canvas, path: Path, frame: BackdropFrame, x: Float, y: Float,
             width: Float, height: Float, opacity: Float) {
        if (noTexture || !canvas.isHardwareAccelerated || !inside(frame, x, y, width, height)) return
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
            surface.shader = image
            surface.alpha = (255f * opacity).toInt().coerceIn(0, 255)
            canvas.drawPath(path, surface)
        } catch (_: Throwable) {
            noTexture = true
            release()
        }
    }

    private fun inside(frame: BackdropFrame, x: Float, y: Float, w: Float, h: Float) =
        !frame.bitmap.isRecycled && !frame.screenRect.isEmpty && x >= frame.screenRect.left &&
            y >= frame.screenRect.top && x + w <= frame.screenRect.right && y + h <= frame.screenRect.bottom
}
