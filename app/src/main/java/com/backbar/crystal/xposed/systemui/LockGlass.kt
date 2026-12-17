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
    private var pinFrost: RuntimeShader? = null
    private var source: Bitmap? = null
    private var texture: BitmapShader? = null
    private val transform = Matrix()
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
    private var unavailable = false
    private var noFrost = false
    private var noPinFrost = false

    fun release() {
        lens = null
        frost = null
        pinFrost = null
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
            // Blur the local wallpaper before drawing the luminous edge. The
            // native digit stays sharp and no keypad/window pixels are sampled.
            if (!drawPinFrost(canvas, frame, x, y, size, r, light)) return false
            val optics = lens ?: BackdropV2Lens().also { lens = it }
            // The continuous mode has its own curved signed-distance mask.
            optics.draw(canvas, shape, frame, x, y, size, size, radii,
                r * (.18f + .035f * light), r * (.095f + .02f * light),
                continuousEdge = true, fast = true, opacity = .14f + .10f * light,
                dispersionOverride = .18f, clearCover = true)
            true
        } catch (_: Throwable) {
            unavailable = true
            release()
            false
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun drawPinFrost(canvas: Canvas, frame: BackdropFrame, x: Float, y: Float,
                             size: Float, radius: Float, light: Float): Boolean {
        if (noPinFrost) return false
        return try {
            val shader = pinFrost ?: RuntimeShader(PIN_FROST).also { pinFrost = it }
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
            shader.setFloatUniform("spread", radius * .82f)
            shader.setFloatUniform("lift", .13f + .05f * light)
            surface.shader = shader
            surface.alpha = 255
            canvas.drawPath(shape, surface)
            true
        } catch (_: Throwable) {
            noPinFrost = true
            false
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
        // Separate PIN-only filter. Broad, normalized symmetric taps retain
        // local hue but suppress wallpaper detail rather than exposing a sharp
        // image through the key. No allocation or full-screen blur per key.
        const val PIN_FROST = """
            uniform shader wall;
            uniform float spread;
            uniform float lift;
            half4 main(float2 p) {
                float2 a = float2(spread, 0.0);
                float2 b = float2(0.0, spread);
                half4 sum = wall.eval(p) * 4.0;
                sum += 2.0 * (wall.eval(p+a) + wall.eval(p-a) + wall.eval(p+b) + wall.eval(p-b));
                sum += wall.eval(p+a+b) + wall.eval(p+a-b) + wall.eval(p-a+b) + wall.eval(p-a-b);
                sum += 0.5 * (wall.eval(p+2.0*a) + wall.eval(p-2.0*a) +
                              wall.eval(p+2.0*b) + wall.eval(p-2.0*b));
                half4 soft = sum / 18.0;
                half3 rgb = soft.rgb / max(soft.a, half(0.001));
                half gray = dot(rgb, half3(0.2126, 0.7152, 0.0722));
                rgb = mix(half3(gray), rgb, half(0.88));
                rgb = mix(rgb * half(0.78), half3(1.0), half(lift));
                return half4(clamp(rgb, half3(0.0), half3(0.76)), 1.0);
            }
        """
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
