package com.backbar.crystal.xposed.apps

import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.backbar.crystal.data.source.PhotoFit
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** A stationary photo under the scrolling list, with one shared lens.
 * Never draw over labels, icons, toggles, or touch targets. */
internal class SettingsPhotoSurface(group: ViewGroup, val image: Bitmap) :
    ViewTreeObserver.OnPreDrawListener {
    private val host = WeakReference(group)
    private val original = group.background
    private val cards = WeakHashMap<View, Pane>()
    private val dark = (group.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val density = group.resources.displayMetrics.density
    private val photo = Pane(null, original)
    private var lens: BackdropV2Lens? = null
    private var rejected = false
    private var frame: BackdropFrame? = null
    private var width = 0
    private var height = 0
    private val filter = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) 0x95212A39.toInt() else 0xA8F5F8FF.toInt()
    }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, density * .8f)
    }

    fun start() {
        val group = host.get() ?: return
        replace(group, photo)
        group.viewTreeObserver.addOnPreDrawListener(this)
        group.invalidate()
    }

    private fun replace(v: View, value: Drawable?) {
        val l = v.paddingLeft
        val t = v.paddingTop
        val r = v.paddingRight
        val b = v.paddingBottom
        v.background = value
        if (l != v.paddingLeft || t != v.paddingTop || r != v.paddingRight || b != v.paddingBottom)
            v.setPadding(l,t,r,b)
    }

    fun restore() {
        val group = host.get()
        if (group != null) {
            group.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            if (group.background === photo) replace(group, original)
        }
        for ((view, pane) in cards.toMap()) if (view.background === pane) replace(view, pane.stock)
        cards.clear()
        lens = null
    }

    override fun onPreDraw(): Boolean {
        val group = host.get() ?: return true
        runCatching {
            if (group.width <= 0 || group.height <= 0) return true
            val resized = width != group.width || height != group.height
            if (resized) {
                width = group.width
                height = group.height
                val s = PhotoFit.cover(image.width, image.height, width, height)
                val w = kotlin.math.ceil(image.width * s).toInt()
                val h = kotlin.math.ceil(image.height * s).toInt()
                val x = (width-w)/2
                val y = (height-h)/2
                frame = BackdropFrame(image, Rect(x,y,x+w,y+h), image.width.toFloat()/w)
                photo.invalidateSelf()
            }
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child.width <= 0 || child.height <= 0) continue
                var pane = cards[child]
                if (pane == null || child.background !== pane) {
                    pane = Pane(WeakReference(child), child.background)
                    cards[child] = pane
                    replace(child, pane)
                }
                if (resized || pane.lastY != child.y || pane.lastX != child.x) {
                    pane.lastY = child.y
                    pane.lastX = child.x
                    pane.invalidateSelf()
                }
            }
        }.onFailure { runCatching { restore() } }
        return true
    }

    private inner class Pane(val owner: WeakReference<View>?, val stock: Drawable?) : Drawable() {
        private val path = Path()
        private val radii = FloatArray(4)
        private val area = RectF()
        private var edge: LinearGradient? = null
        var lastY = Float.NaN
        var lastX = Float.NaN
        private var pressed = false

        override fun isStateful() = owner != null
        override fun onStateChange(state: IntArray): Boolean {
            val next = state.contains(android.R.attr.state_pressed) || state.contains(android.R.attr.state_focused)
            if (next == pressed) return false
            pressed = next
            invalidateSelf()
            return true
        }

        override fun onBoundsChange(bounds: Rect) {
            if (owner == null || bounds.isEmpty) return
            val side = minOf(8f*density, bounds.width() * .025f)
            val gap = minOf(2f*density, bounds.height() * .06f)
            area.set(side, gap, bounds.width() - side, bounds.height() - gap)
            val radius = minOf(22f*density, area.height()*.48f, area.width()*.5f)
            radii.fill(radius)
            path.rewind()
            path.addRoundRect(0f,0f,area.width(),area.height(),radius,radius,Path.Direction.CW)
            edge = LinearGradient(0f,0f,area.width()*.68f,area.height(),
                intArrayOf(0xBFFFFFFF.toInt(),0x20FFFFFF,0x0CFFFFFF,0x75FFFFFF),
                floatArrayOf(0f,.26f,.64f,1f), Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: Canvas) {
            val source = frame ?: return
            if (owner == null) {
                canvas.drawBitmap(image, null, source.screenRect, filter)
                canvas.drawColor(if (dark) 0x290A1526 else 0x28FFFFFF)
                return
            }
            if (area.isEmpty || !lastX.isFinite() || !lastY.isFinite()) return
            val save = canvas.save()
            try {
                canvas.translate(area.left, area.top)
                if (!rejected && canvas.isHardwareAccelerated) runCatching {
                    val optics = lens ?: BackdropV2Lens().also { lens = it }
                    optics.draw(canvas,path,source,lastX+area.left,lastY+area.top,area.width(),area.height(),
                        radii,minOf(12f*density,area.height()*.23f),6f*density,continuousEdge=true,
                        fast=true,opacity=.92f,dispersionOverride=.33f,clearCover=true)
                }.onFailure { rejected = true }
                canvas.drawPath(path,cardFill)
                if (pressed) {
                    filter.color = if (dark) 0x39FFFFFF else 0x24003060
                    canvas.drawPath(path,filter)
                    filter.color = Color.WHITE
                }
                shine.shader = edge
                canvas.drawPath(path,shine)
            } finally { canvas.restoreToCount(save) }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
