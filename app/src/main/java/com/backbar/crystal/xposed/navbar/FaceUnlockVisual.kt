package com.backbar.crystal.xposed.navbar

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.navbar.face.NativeFaceAnimation
import java.lang.ref.WeakReference

/** A small noninteractive glyph. Never dim or cover the credential screen. */
internal class FaceUnlockVisual(root: View) : Drawable() {
    private val owner = WeakReference(root)
    private var animation: NativeFaceAnimation? = null
    private var cx = 0f
    private var cy = 0f
    private var size = 0f

    fun start() {
        val v = owner.get() ?: return
        val density = v.resources.displayMetrics.density
        val cutout = v.rootWindowInsets?.displayCutout?.boundingRectTop
        cx = if (cutout != null && !cutout.isEmpty) cutout.exactCenterX() else v.width * .5f
        cy = maxOf(49f*density, (cutout?.bottom ?: 0) + 26f*density)
        size = 40f*density
        setBounds((cx-size).toInt(), (cy-size).toInt(), (cx+size).toInt(), (cy+size).toInt())
        animation = NativeFaceAnimation().also { it.begin() }
        invalidateSelf()
    }

    fun stop() {
        val previous = animation
        animation = null
        previous?.reset()
    }

    override fun draw(canvas: Canvas) {
        val a = animation ?: return
        if (!isVisible || owner.get()?.isAttachedToWindow != true) return
        Guard.run("FaceUnlockVisual.glyph", Unit) { a.draw(canvas, cx, cy, size) }
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
