package com.backbar.crystal.xposed.apps

import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.backbar.crystal.xposed.hook.call
import java.lang.ref.WeakReference
import java.util.WeakHashMap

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
    private var layout: WindowPhotoLayout? = null
    private val xy = IntArray(2)
    private var rootX = 0
    private var rootY = 0
    private var listTop = 0
    private val scrims = WeakHashMap<View, MutableMap<String,Layer>>()
    private val headers = WeakHashMap<View, Boolean>()
    private var rediscover = true
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { rediscover = true }
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veil = Paint()
    private val dest = Rect()
    private class Layer(val saved: Drawable?, val applied: Drawable)
    private companion object {
        val SCRIMS = listOf("ContentScrim","StatusBarScrim")
        val owners = WeakHashMap<View, WeakReference<SettingsPhotoSurface>>()
    }

    fun active() = ready

    fun start() {
        val list = host.get() ?: return
        tree = WeakReference(list.viewTreeObserver)
        list.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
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
        for ((view, saved) in scrims.toMap()) for ((name, layer) in saved) {
            if (view.call("get$name") === layer.applied) view.call("set$name",layer.saved)
        }
        scrims.clear()
        headers.clear()
        layout = null
        rediscover = true
        for (v in layers.keys.toList()) clear(v)
        panes.clear()
    }

    fun restore() {
        val observer = tree.get()?.takeIf { it.isAlive } ?: host.get()?.viewTreeObserver
        observer?.takeIf { it.isAlive }?.let {
            it.removeOnGlobalLayoutListener(layoutListener)
            it.removeOnPreDrawListener(this)
        }
        release()
    }

    private fun transparent(v: View) {
        val current = v.background ?: return
        if (layers[v]?.applied === current) return
        apply(v, ColorDrawable(Color.TRANSPARENT))
    }

    private fun updateLayout(root: View, list: ViewGroup) {
        root.getLocationInWindow(xy)
        rootX = xy[0]
        rootY = xy[1]
        list.getLocationInWindow(xy)
        listTop = xy[1] - rootY
        if (layout?.width == root.width && layout?.height == root.height) return
        val crop = WindowPhotoLayout.create(image.width,image.height,root.width,root.height)
        layout = crop
        rediscover = true
        veil.shader = LinearGradient(0f,0f,0f,crop.height.toFloat(),
            if (dark) intArrayOf(0x76040A16,0x31040A16,0x30040A16,0x66040A16)
            else intArrayOf(0xAAFFFFFF.toInt(),0x46FFFFFF,0x46FFFFFF,0x96FFFFFF.toInt()),
            floatArrayOf(0f,.19f,.8f,1f), Shader.TileMode.CLAMP)
    }

    private fun wallpaper(view: View) {
        val existing = layers[view]?.applied
        val plane = if (existing is Photo && view.background === existing) existing else {
            clear(view)
            Photo().also { apply(view,it) }
        }
        view.getLocationInWindow(xy)
        plane.align(xy[0]-rootX,xy[1]-rootY)
    }

    private fun clearScrims(v: View) {
        // Material draws these separately from the app-bar background.
        for (name in SCRIMS) {
            val stock = v.call("get$name") as? Drawable ?: continue
            val saved = scrims.getOrPut(v) { HashMap() }
            if (saved[name]?.applied === stock) continue
            val empty = ColorDrawable(Color.TRANSPARENT)
            v.call("set$name", empty)
            if (v.call("get$name") === empty) saved[name] = Layer(stock,empty)
        }
    }

    private fun discover(v: View, depth: Int) {
        if (depth > 6 || v === host.get() || !v.isShown) return
        val name = v.javaClass.simpleName
        if (name.contains("RecyclerView") || name.contains("ListView") ||
            name.contains("Search") || name.contains("Dialog")) return
        val crop = layout ?: return
        val bar = name.endsWith("Toolbar") || name.endsWith("AppBarLayout") ||
            name.endsWith("CollapsingToolbarLayout") || name.endsWith("ActionBarContainer")
        val strip = v.id == android.R.id.statusBarBackground || v.id == android.R.id.navigationBarBackground
        if (bar || strip) {
            headers[v] = name.endsWith("CollapsingToolbarLayout")
        } else if (v.background != null && !v.isClickable && !v.isFocusable &&
            (v is ViewGroup || v.javaClass == View::class.java) && v.width >= crop.width*.90f) {
            v.getLocationInWindow(xy)
            if (WindowPhotoLayout.edgeBand(v.width,v.height,xy[1]-rootY,crop.width,crop.height,
                    listTop, v.isLongClickable)) headers[v] = false
        }
        if (v !is ViewGroup || name.endsWith("Toolbar")) return
        for (i in 0 until v.childCount) discover(v.getChildAt(i),depth+1)
    }

    private fun prepare(list: ViewGroup, root: View): Boolean {
        if (root.width <= 0 || root.height <= 0 || root === list) return false
        if (window.get() !== root) {
            release()
            val old = owners[root]?.get()
            if (old != null && old.host.get()?.isShown == true) return false
            old?.release()
            owners[root] = WeakReference(this)
            window = WeakReference(root)
        }
        updateLayout(root,list)
        wallpaper(root)
        var node: View = list
        var backed = false
        while (node !== root) {
            val parent = node.parent as? ViewGroup ?: return false
            // The nearest full-width host covers the gutters even when a
            // Samsung background is drawn above the window's own drawable.
            if (!backed && node !== list && node.width >= root.width && node.height >= list.height) {
                wallpaper(node)
                backed = true
            } else if (node === list) wallpaper(node) else {
                if (layers[node]?.applied is Photo) clear(node)
                transparent(node)
            }
            if (rediscover) for (i in 0 until parent.childCount) {
                val peer = parent.getChildAt(i)
                if (peer !== node) discover(peer,0)
            }
            node = parent
        }
        rediscover = false
        for ((v, collapsing) in headers) {
            if (!v.isShown || v.rootView !== root) continue
            if (collapsing) clearScrims(v)
            wallpaper(v)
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

    // Each layer samples the same bitmap in window coordinates. Changing
    // the layer position only shifts the sampling origin, never the crop.
    private inner class Photo : Surface() {
        private var x = 0
        private var y = 0
        private var crop: WindowPhotoLayout? = null
        fun align(newX: Int, newY: Int) {
            if (crop === layout && x == newX && y == newY) return
            x = newX
            y = newY
            crop = layout
            invalidateSelf()
        }
        override fun draw(c: Canvas) {
            val frame = crop ?: return
            if (bounds.isEmpty || image.isRecycled) return
            val save = c.save()
            try {
                c.clipRect(bounds)
                dest.set(frame.localX(frame.left,x),frame.localY(frame.top,y),
                    frame.localX(frame.right,x),frame.localY(frame.bottom,y))
                c.drawBitmap(image,null,dest,filter)
                c.translate(-x.toFloat(),-y.toFloat())
                c.drawRect(0f,0f,frame.width.toFloat(),frame.height.toFloat(),veil)
            } finally { c.restoreToCount(save) }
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
