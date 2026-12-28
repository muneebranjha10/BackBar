package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.view.View
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Each blur region belongs to the exact background and ViewRoot that created it. */
internal object LockCardBlur : View.OnAttachStateChangeListener {
    private class Region(val drawable: Drawable) {
        private val blur = setter("setBlurRadius", Integer.TYPE)
        private val radius = setter("setCornerRadius", java.lang.Float.TYPE)
        private fun setter(name: String, type: Class<*>): Method =
            drawable.javaClass.getMethod(name, type).apply { isAccessible = true }

        init {
            runCatching {
                setter("setPorterDuffMode", PorterDuff.Mode::class.java).invoke(drawable, PorterDuff.Mode.SRC_OVER)
            }
            setter("setColor", Integer.TYPE).invoke(drawable, 0x120D1420)
        }

        fun show(canvas: Canvas, width: Int, height: Int, corner: Float, pixels: Int, alpha: Int) {
            drawable.setBounds(0, 0, width, height)
            radius.invoke(drawable, corner)
            drawable.alpha = alpha
            blur.invoke(drawable, pixels)
            drawable.draw(canvas)
        }

        fun close() {
            runCatching { blur.invoke(drawable, 0) }
            drawable.alpha = 0
            drawable.callback = null
        }
    }

    private val regions = WeakHashMap<View, Region>()
    private var retryAt = 0L
    private var logged = false

    fun ready(v: View) = WindowBlurState.enabled && regions.containsKey(v)

    fun drop(v: View) {
        val region = regions.remove(v) ?: return
        v.removeOnAttachStateChangeListener(this)
        runCatching { region.close() }
    }

    fun reset() {
        regions.keys.toList().forEach(::drop)
        retryAt = 0L
    }

    override fun onViewDetachedFromWindow(v: View) = drop(v)
    override fun onViewAttachedToWindow(v: View) = Unit

    fun paint(v: View, canvas: Canvas, width: Int, height: Int, corner: Float,
              pixels: Int, alpha: Int): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (pixels <= 0 || now < retryAt || !canvas.isHardwareAccelerated) return false
        return try {
            if (!WindowBlurState.enabled) return false
            val region = regions[v] ?: run {
                val drawable = v.call("getViewRootImpl").call("createBackgroundBlurDrawable") as? Drawable
                    ?: error("blur drawable unavailable")
                Region(drawable).also {
                    drawable.callback = v
                    v.addOnAttachStateChangeListener(this)
                    regions[v] = it
                    // Let the next native fill show the confirmed blur region.
                    v.postInvalidateOnAnimation()
                }
            }
            region.show(canvas,width,height,corner,pixels,alpha)
            if (!logged) {
                logged = true
                HookEnv.log("Lock cards: system blur active")
            }
            true
        } catch (_: Throwable) {
            drop(v)
            retryAt = now + 15000L
            false
        }
    }
}
