package com.backbar.crystal.xposed.apps

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import android.view.WindowManager
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Visual-only native text menu treatment. Never inspects menu labels or clipboard contents. */
internal object TextToolbarGlass {
    private val installed = AtomicBoolean()
    private val panels = WeakHashMap<View, WeakReference<Finish>>()
    private fun active() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.SEARCH_BARS,false)
    fun install() {
        if (!installed.compareAndSet(false,true)) return
        val type = HookEnv.findClass("com.android.internal.widget.floatingtoolbar.LocalFloatingToolbarPopup")
        val hooks = type.hookAllAfter("preparePopupContent") { chain,_ ->
            Guard.run("TextToolbarGlass.prepare",Unit) {
                val popup = chain.thisObject
                val parent = popup.field("mParentRoot") as? View ?: return@run
                val flags = (parent.layoutParams as? WindowManager.LayoutParams)?.flags ?: return@run
                if (flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return@run
                val container = popup.field("mContentContainer") as? View
                val main = popup.field("mMainPanel") as? View
                val overflow = popup.field("mOverflowPanel") as? View
                if (container?.background != null) decorate(container,parent)
                else listOfNotNull(main,overflow).forEach { decorate(it,parent) }
            }
        }
        ModulePrefs.addListener { _ ->
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                panels.keys.toList().forEach { it.invalidate() }
            }
        }
        HookEnv.log("TextToolbarGlass: $hooks native toolbar hooks")
    }
    private fun decorate(view: View,parent: View) {
        val stock = view.background ?: return
        if(stock is Finish) return
        val finish = Finish(view,parent,stock)
        view.background=finish
        panels[view]=WeakReference(finish)
    }

    private class Finish(view: View,parent: View,stock: Drawable) : DrawableWrapper(stock) {
        private val host = WeakReference(view)
        private val parentRoot = WeakReference(parent)
        private val path = Path()
        private val rect = RectF()
        private val outline = Outline()
        private val nativeRect = Rect()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            super.draw(canvas)
            val view = host.get() ?: return
            val parent = parentRoot.get() ?: return
            val flags = (parent.layoutParams as? WindowManager.LayoutParams)?.flags ?: return
            if (!active() || flags and WindowManager.LayoutParams.FLAG_SECURE != 0 ||
                !canvas.isHardwareAccelerated || bounds.isEmpty || !view.isShown) return
            val stock = drawable ?: return
            outline.setEmpty()
            stock.getOutline(outline)
            rect.set(bounds)
            if (outline.getRect(nativeRect) && !nativeRect.isEmpty) rect.set(nativeRect)
            val density = view.resources.displayMetrics.density
            val radius = (if(outline.radius > 0f) outline.radius else 14f*density)
                .coerceIn(0f,minOf(rect.width(),rect.height())/2f)
            if(rect.isEmpty) return
            val radii = FloatArray(8){radius}
            val dark = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
            path.rewind()
            path.addRoundRect(rect,radii,Path.Direction.CW)
            paint.color = if(dark) 0x3517191D else 0x30FFFFFF
            paint.alpha = (Color.alpha(paint.color)*stock.alpha/255f).toInt()
            canvas.drawPath(path,paint)
            GlassRim.draw(canvas,rect,radii,density,stock.alpha/255f,rim=.8f,reflection=.65f)
        }
    }
}
