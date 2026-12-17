package com.backbar.crystal.xposed.apps

import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.backbar.crystal.data.source.PhotoFit
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.ceil

/** One stationary, center-cropped photo per visible Settings window.
 * Keep the OEM layout, icons, labels, focus and touch handling. */
internal class SettingsPhotoSurface(group: ViewGroup, val image: Bitmap) :
    ViewTreeObserver.OnPreDrawListener {
    private val host = WeakReference(group)
    private val dark = (group.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val d = group.resources.displayMetrics.density
    private val layers = WeakHashMap<View, Layer>()
    private val panes = WeakHashMap<View, Section>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val divider = Paint().apply {
        color = if (dark) 0x22FFFFFF else 0x200B1930
        strokeWidth = maxOf(1f, .45f*d)
    }
    private var window = WeakReference<View>(null)
    private var tree = WeakReference<ViewTreeObserver>(null)
    private var ready = false
    private class Layer(val saved: Drawable?, val applied: Drawable)
    private companion object {
        val owners = WeakHashMap<View, WeakReference<SettingsPhotoSurface>>()
    }

    fun active() = ready

    fun start() {
        val list = host.get() ?: return
        tree = WeakReference(list.viewTreeObserver)
        list.viewTreeObserver.addOnPreDrawListener(this)
        list.invalidate()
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

    private fun apply(v: View, drawable: Drawable) {
        if (v.background === drawable) return
        layers[v] = Layer(v.background, drawable)
        replace(v, drawable)
    }

    private fun clear(v: View) {
        val layer = layers.remove(v) ?: return
        if (v.background === layer.applied) replace(v, layer.saved)
    }

    private fun release() {
        ready = false
        window.get()?.let { if (owners[it]?.get() === this) owners.remove(it) }
        window.clear()
        for (v in layers.keys.toList()) clear(v)
        panes.clear()
    }

    fun restore() {
        val observer = tree.get()?.takeIf { it.isAlive } ?: host.get()?.viewTreeObserver
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        release()
    }

    private fun transparent(v: View) {
        val current = v.background ?: return
        if (layers[v]?.applied === current) return
        apply(v, ColorDrawable(Color.TRANSPARENT))
    }

    private fun header(v: View, depth: Int) {
        if (depth > 5 || v !is ViewGroup || v === host.get()) return
        val name = v.javaClass.simpleName
        if (name.endsWith("Toolbar") || name.endsWith("AppBarLayout") ||
            name.endsWith("CollapsingToolbarLayout") || name.endsWith("ActionBarContainer")) {
            transparent(v)
        }
        if (name.contains("RecyclerView") || name.contains("ListView")) return
        for (i in 0 until v.childCount) header(v.getChildAt(i), depth + 1)
    }

    private fun prepare(list: ViewGroup, root: View): Boolean {
        if (window.get() !== root) {
            release()
            val old = owners[root]?.get()
            if (old != null && old.host.get()?.isShown == true) return false
            old?.release()
            owners[root] = WeakReference(this)
            window = WeakReference(root)
            apply(root, Photo())
        }
        if (root.background !== layers[root]?.applied || root.background == null) apply(root, Photo())
        var node: View = list
        while (node !== root) {
            transparent(node)
            val parent = node.parent as? ViewGroup ?: return false
            if (node !== list || !ready) {
                for (i in 0 until parent.childCount) {
                    val peer = parent.getChildAt(i)
                    if (peer !== node && peer is ViewGroup &&
                        (peer.javaClass.simpleName.contains("Bar") ||
                            peer.javaClass.simpleName.contains("Toolbar") || !ready)) header(peer, 0)
                }
            }
            node = parent
        }
        return true
    }

    private fun row(v: View?) = v != null && PhotoSection.row(v.height, d, v.visibility == View.VISIBLE)
    private fun joined(a: View?, b: View?) = a != null && b != null && row(a) && row(b) &&
        PhotoSection.joined(b.top - a.bottom, d)

    override fun onPreDraw(): Boolean {
        val list = host.get() ?: return true
        runCatching {
            if (!list.isShown || list.width <= 0 || list.height <= 0 || !list.isAttachedToWindow) {
                if (ready) release()
                return true
            }
            if (!prepare(list, list.rootView)) return true
            for (i in 0 until list.childCount) {
                val child = list.getChildAt(i)
                if (child.width <= 0) continue
                if (!row(child)) {
                    if (child.background is Section) clear(child)
                    transparent(child)
                    continue
                }
                val pane = panes.getOrPut(child) { Section() }
                if (child.background !== pane) {
                    clear(child)
                    apply(child, pane)
                }
                pane.shape(!joined(list.getChildAt(i-1), child), !joined(child, list.getChildAt(i+1)))
            }
            ready = true
        }.onFailure { runCatching { restore() } }
        return true
    }

    private abstract class Surface : Drawable() {
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private inner class Photo : Surface() {
        private val dest = Rect()
        private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
        private val veil = Paint()
        override fun onBoundsChange(b: Rect) {
            if (b.isEmpty) return
            val scale = PhotoFit.cover(image.width, image.height, b.width(), b.height())
            val w = ceil(image.width * scale).toInt()
            val h = ceil(image.height * scale).toInt()
            val x = b.left + (b.width()-w)/2
            val y = b.top + (b.height()-h)/2
            dest.set(x,y,x+w,y+h)
            veil.shader = LinearGradient(0f,b.top.toFloat(),0f,b.bottom.toFloat(),
                if (dark) intArrayOf(0x86040A16.toInt(),0x35040A16,0x31040A16,0x73040A16)
                else intArrayOf(0xAAFFFFFF.toInt(),0x46FFFFFF,0x46FFFFFF,0x96FFFFFF.toInt()),
                floatArrayOf(0f,.19f,.8f,1f), Shader.TileMode.CLAMP)
        }
        override fun draw(c: Canvas) {
            if (dest.isEmpty) return
            c.drawBitmap(image, null, dest, filter)
            c.drawRect(bounds, veil)
        }
    }

    private inner class Section : Surface() {
        private val path = Path()
        private var first = false
        private var last = false
        private var pressed = false
        private val reflection = Paint(Paint.ANTI_ALIAS_FLAG)
        fun shape(top: Boolean, bottom: Boolean) {
            if (top == first && bottom == last) return
            first = top
            last = bottom
            onBoundsChange(bounds)
            invalidateSelf()
        }
        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean {
            val next = state.contains(android.R.attr.state_pressed) || state.contains(android.R.attr.state_focused)
            if (next == pressed) return false
            pressed = next
            invalidateSelf()
            return true
        }
        override fun onBoundsChange(b: Rect) {
            path.rewind()
            if (b.isEmpty) return
            val r = PhotoSection.radius(b.width(), b.height(), d)
            val t = if (first) r else 0f
            val u = if (last) r else 0f
            path.addRoundRect(RectF(b), floatArrayOf(t,t,t,t,u,u,u,u), Path.Direction.CW)
            reflection.shader = LinearGradient(0f,0f,0f,minOf(9f*d,b.height().toFloat()),
                0x30FFFFFF,0x00FFFFFF,Shader.TileMode.CLAMP)
        }
        override fun draw(c: Canvas) {
            fill.color = if (dark) 0x72111C2C else 0xA6FBFCFF.toInt()
            c.drawPath(path, fill)
            if (first) c.drawPath(path, reflection)
            if (!last && bounds.width() > 84f*d)
                c.drawLine(60f*d,bounds.bottom-.5f*d,bounds.right-16f*d,bounds.bottom-.5f*d,divider)
            if (pressed) {
                fill.color = if (dark) 0x34FFFFFF else 0x20003060
                c.drawPath(path, fill)
            }
        }
    }
}
