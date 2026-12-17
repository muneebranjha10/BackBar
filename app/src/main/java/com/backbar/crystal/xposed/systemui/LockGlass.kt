package com.backbar.crystal.xposed.systemui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens

/**
 * A single wallpaper material per host. The existing Kyant lens bends the
 * rim. A softer interior scatters the wallpaper underneath the highlight.
 * Never sample the window, notification content or any keypad view.
 */
internal class LockGlass {
    private val location = IntArray(2)
    private val shape = Path()
    private val radii = FloatArray(4)
    private var lens: BackdropV2Lens? = null
    private var frost: RuntimeShader? = null
    private var source: Bitmap? = null
    private var texture: BitmapShader? = null
    private val transform = Matrix()
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
    private var unavailable = false
    private var noFrost = false

    fun release() {
        lens = null
        frost = null
        texture = null
        source = null
        surface.shader = null
    }

    /** Both layers are behind the number. Only the wallpaper supplies pixels. */
    fun key(canvas: Canvas, key: View, cx: Float, cy: Float, r: Float, light: Float): Boolean {
        if (unavailable || !canvas.isHardwareAccelerated || r <= 0f) return false
        val save = canvas.save()
        return try {
            val frame = IosNotificationCards.lockFrame(key) ?: return false
            key.getLocationOnScreen(location)
            val x = location[0] + cx - r
            val y = location[1] + cy - r
            val size = 2f * r
            if (!inside(frame, x, y, size, size)) return false
            radii.fill(r)
            canvas.translate(cx - r, cy - r)
            shape.rewind()
            shape.addCircle(r, r, r, Path.Direction.CW)
            card(canvas, shape, frame, x, y, size, size, key.resources.displayMetrics.density, 190)
            val optics = lens ?: BackdropV2Lens().also { lens = it }
            // The continuous mode has its own curved signed-distance mask.
            optics.draw(canvas, shape, frame, x, y, size, size, radii,
                r * (.46f + .08f * light), r * (.26f + .05f * light),
                continuousEdge = true, fast = true, opacity = .98f - .10f * light,
                dispersionOverride = .48f, clearCover = true)
        } catch (_: Throwable) {
            unavailable = true
            release()
            false
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun card(canvas: Canvas, path: Path, frame: BackdropFrame, x: Float, y: Float,
             width: Float, height: Float, density: Float, alpha: Int) {
        if (noFrost || !canvas.isHardwareAccelerated || !inside(frame, x, y, width, height)) return
        try {
            val shader = frost ?: RuntimeShader(FROST).also { frost = it }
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
            shader.setInputShader("wall", image)
            shader.setFloatUniform("spread", minOf(density * 6.5f, height * .12f))
            surface.shader = shader
            // Keep most of the native contrast layer under system text.
            surface.alpha = (alpha * .45f).toInt().coerceIn(0, 255)
            canvas.drawPath(path, surface)
        } catch (_: Throwable) {
            noFrost = true
            release()
        }
    }

    private fun inside(frame: BackdropFrame, x: Float, y: Float, w: Float, h: Float) =
        !frame.bitmap.isRecycled && !frame.screenRect.isEmpty && x >= frame.screenRect.left &&
            y >= frame.screenRect.top && x + w <= frame.screenRect.right && y + h <= frame.screenRect.bottom

    private companion object {
        // Weighted, symmetric taps on the downsampled lock wallpaper.
        const val FROST = """
            uniform shader wall;
            uniform float spread;
            half4 main(float2 p) {
                float2 a = float2(spread, 0.0);
                float2 b = float2(0.0, spread);
                half4 sum = wall.eval(p) * 4.0;
                sum += 2.0 * (wall.eval(p+a) + wall.eval(p-a) + wall.eval(p+b) + wall.eval(p-b));
                sum += wall.eval(p+a+b) + wall.eval(p+a-b) + wall.eval(p-a+b) + wall.eval(p-a-b);
                return sum * 0.0625;
            }
        """
    }
}
