package com.backbar.crystal.xposed.systemui

import android.graphics.Bitmap
import com.backbar.crystal.xposed.glass.LiquidGlassShader
import com.backbar.crystal.data.source.PrefKeys
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import android.app.ActivityManager
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.glass.BackdropFrame

/**
 * A single wallpaper material per host. The PIN lens uses only the aligned wallpaper texture.
 * Never sample the window, notification content or any keypad view.
 */
internal class LockGlass {
    private val compat = com.backbar.crystal.xposed.glass.CanvasLens()
    private val location = IntArray(2)
    private val shape = Path()
    private var source: Bitmap? = null
    private var texture: BitmapShader? = null
    private val transform = Matrix()
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cardLens: android.graphics.RuntimeShader? = null
    private var lens: android.graphics.RuntimeShader? = null
    var lensDrawn = false
        private set
    var material = "highlights"
        private set
    private var lensRetryAt = 0L
    private var textureRetryAt = 0L

    private var retained: BackdropFrame? = null
    private var retainedUser = -1
    private var retainedRemote = false
    private var retainedWidth = 0
    private var retainedHeight = 0
    private var retainedGeneration = LockWallpaperTracker.generation

    fun release() {
        retained = null
        retainedUser = -1
        compat.clear()
        lensDrawn = false
        lensRetryAt = 0L
        textureRetryAt = 0L
        lens = null
        cardLens = null
        texture = null
        source = null
        surface.shader = null
    }

    /** The material stays behind the number. Only the wallpaper supplies pixels. */
    fun key(canvas: Canvas, key: View, cx: Float, cy: Float, r: Float, light: Float, ios: Boolean = false, alpha: Float = 1f, expansion: Float = light) {
        lensDrawn = false
        material = "highlights"
        if (android.os.SystemClock.uptimeMillis() < textureRetryAt || r <= 0f) return
        val save = canvas.save()
        try {
            val tracked = IosNotificationCards.lockFrame(key)
            key.getLocationOnScreen(location)
            val x = location[0] + cx - r
            val y = location[1] + cy - r
            val size = 2f * r
            // A cropped engine frame may cover the clock but miss lower keys.
            val frame = if (tracked != null && inside(tracked,x,y,size,size)) {
                if (retained !== tracked) {
                    retainedUser = key.context.call("getUserId") as? Int ?: -1
                    retainedRemote = LockGlassAsset.remotePackage(retainedUser) != null &&
                        IosNotificationCards.live(tracked)
                    retainedWidth = key.rootView.width
                    retainedHeight = key.rootView.height
                    retainedGeneration = LockWallpaperTracker.generation
                    retained = tracked
                }
                tracked
            } else {
                val user = key.context.call("getUserId") as? Int ?: return
                if (user < 0 || ActivityManager::class.java.callStatic("getCurrentUser") != user) {
                    release()
                    return
                }
                val root = key.rootView
                val valid = IosPin.canReuseBackdrop(retainedUser,user,
                    root.width == retainedWidth && root.height == retainedHeight,
                    retainedGeneration == LockWallpaperTracker.generation &&
                        (!retainedRemote || SamsungLockWallpaper.latest(user) === retained?.bitmap),
                    key.isAttachedToWindow && key.isShown && key.windowVisibility == View.VISIBLE &&
                        key.display?.displayId == 0 && !DozeTracker.isDozing)
                if (!valid) retained = null
                retained?.takeIf { inside(it,x,y,size,size) }
                    ?: LockGlassAsset.frame(root,user)?.takeIf { inside(it,x,y,size,size) } ?: return
            }
            canvas.translate(cx - r, cy - r)
            shape.rewind()
            shape.addCircle(r, r, r, Path.Direction.CW)
            // A single circular mask prevents the square lens corners and
            // an extra inner ring from showing through on high contrast photos.
            transmit(canvas, shape, frame, x, y, size, size,
                alpha,
                key.resources.displayMetrics.density, light, frost = ios, expansion = expansion)
            if (lensDrawn && material == "glasmio" && IosNotificationCards.live(frame)) material = "live"
        } catch (_: Throwable) {
            release()
            textureRetryAt = android.os.SystemClock.uptimeMillis() + 750L
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun transmit(canvas: Canvas, path: Path, frame: BackdropFrame, x: Float, y: Float,
             width: Float, height: Float, opacity: Float,
             density: Float = 0f, press: Float = 0f, frost: Boolean = false, cardRadii: FloatArray? = null, expansion: Float = press) {
        val now = android.os.SystemClock.uptimeMillis()
        lensDrawn = false
        if (now < textureRetryAt || frame.bitmap.isRecycled || frame.screenRect.isEmpty) return
        if (density > 0f && !inside(frame, x, y, width, height)) return
        try {
            if (density > 0f && (!canvas.isHardwareAccelerated || now < lensRetryAt)) {
                lensDrawn = compat.key(canvas,frame,x,y,width*.5f,press,opacity,frost)
                if (lensDrawn) material = "canvas"
                return
            }
            if (!canvas.isHardwareAccelerated && frame.bitmap.config == Bitmap.Config.HARDWARE) return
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
            if (density > 0f) {
                try {
                    val shader = lens ?: IosPinLens.make().also { lens = it }
                    shader.setInputShader("content", image)
                    shader.setFloatUniform("radius", width * .5f)
                    shader.setFloatUniform("density", density)
                    shader.setFloatUniform("press", press)
                    shader.setFloatUniform("expansion", expansion)
                    shader.setFloatUniform("frost", if (frost) 1f else 0f)
                    surface.shader = shader
                    surface.alpha = (opacity * 255f).toInt().coerceIn(0, 255)
                    canvas.drawPath(path, surface)
                    lensDrawn = true
                    material = "glasmio"
                    return
                } catch (_: Throwable) {
                    lensRetryAt = now + 5000L
                    lens = null
                    surface.shader = null
                    lensDrawn = compat.key(canvas,frame,x,y,width*.5f,press,opacity,frost)
                    if (lensDrawn) material = "canvas"
                    return
                }
            }
            if (cardRadii != null && canvas.isHardwareAccelerated && now >= lensRetryAt) {
                try {
                    val shader = cardLens ?: LiquidGlassShader.createCard(CARD_SPECTRUM).also { cardLens = it }
                    val config = GlassConfig.surface(PrefKeys.LOCKSCREEN_NOTIFICATIONS)
                    val tint = android.graphics.Color.argb(
                        (GlassConfig.lockscreenNotificationTint * 255f).toInt().coerceIn(0,255), 9, 12, 17)
                    LiquidGlassShader.update(shader, 0f, 0f, width, height, cardRadii, tint,
                        config.style.copy(crystal = true, overlay = false))
                    shader.setFloatUniform("frostPx", minOf(config.blurRadiusPx, height * .16f))
                    shader.setInputShader("image", image)
                    surface.shader = shader
                    surface.alpha = (255f * opacity).toInt().coerceIn(0, 255)
                    canvas.drawPath(path, surface)
                    lensDrawn = true
                    return
                } catch (_: Throwable) {
                    cardLens = null
                    lensRetryAt = now + 5000L
                }
            }
            surface.shader = image
            surface.alpha = (255f * opacity).toInt().coerceIn(0, 255)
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
