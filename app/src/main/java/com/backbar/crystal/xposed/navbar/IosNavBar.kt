package com.backbar.crystal.xposed.navbar

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.GlassConfig
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Original NavBar capsule painters, integrated with LiquidBar's settings and hook lifecycle.
 *  No native drawable, touch region, navigation layout or window flags are modified.
 */
internal object IosNavBar {
    private const val PREFIX = "com.android.systemui.navigationbar.gestural."
    private const val HOME = PREFIX + "NavigationHandle"
    private const val HINT = PREFIX + "NavigationHintHandle"
    private const val DRAWABLE = PREFIX + "GestureHintDrawable"
    private val main = Handler(Looper.getMainLooper())
    private class State {
        val normal = PillPainter()
        val glass = GlassPainter()
        val rect = RectF()
        val display = Point()
    }
    private val states = WeakHashMap<View, State>()
    private val owners = WeakHashMap<LayerDrawable, WeakReference<View>>()
    private val backdrop = NavBackdrop()
    private var config = PillConfig(null)
    private var layerReady = false
    private var logged = false
    private fun enabled() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false)

    fun install(): Int {
        val home = HookEnv.findClass(HOME)
        val hint = HookEnv.findClass(HINT)
        val drawable = HookEnv.findClass(DRAWABLE)
        var hooks = 0
        // GestureHintDrawable inherits LayerDrawable.draw on the supplied Samsung build.
        // Exact-class and registered-owner checks keep every other Android drawable stock.
        if (drawable != null) {
            val method = LayerDrawable::class.java.getDeclaredMethod("draw", Canvas::class.java)
            layerReady = method.intercept { chain ->
                val layer = chain.thisObject as? LayerDrawable
                if (layer == null || layer.javaClass != drawable || !enabled() ||
                    Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
                val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                val owner = owners[layer]?.get() ?: return@intercept chain.proceed()
                if (!owner.isAttachedToWindow || !owner.isShown || layer.numberOfLayers != 2)
                    return@intercept chain.proceed()
                val bounds = layer.bounds
                val a = layer.getDrawable(0)?.alpha ?: return@intercept chain.proceed()
                val d = layer.getDrawable(1)?.alpha ?: return@intercept chain.proceed()
                val alpha = (a + d).coerceIn(0, 255)
                val dark = if (a + d == 0) 0f else d.toFloat() / (a + d)
                val drawn = Guard.run("IosNavBar.layer", false) {
                    draw(owner, canvas, bounds.left.toFloat(), bounds.top.toFloat(),
                        bounds.width(), bounds.height(), dark, alpha, layer)
                }
                if (drawn) null else chain.proceed()
            } != null
            if (layerReady) hooks++
        }
        home?.declaredMethods?.firstOrNull { it.name == "onDraw" &&
            it.parameterTypes.contentEquals(arrayOf(Canvas::class.java)) }?.let { method ->
            if (method.intercept { chain ->
                    val v = chain.thisObject as? View ?: return@intercept chain.proceed()
                    if (!enabled() || !v.isAttachedToWindow || !v.isShown || v.background is LayerDrawable)
                        return@intercept chain.proceed()
                    val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                    val paint = v.field("mPaint") as? Paint ?: return@intercept chain.proceed()
                    val radius = v.field("mRadius") as? Float
                    if (radius != null && radius <= 0f) return@intercept chain.proceed()
                    val dark = (v.field("mDarkIntensity") as? Float)
                        ?: (1f - (0.2126f * Color.red(paint.color) + 0.7152f * Color.green(paint.color) +
                            0.0722f * Color.blue(paint.color)) / 255f)
                    if (Guard.run("IosNavBar.canvas", false) {
                        draw(v, canvas, 0f, 0f, v.width, v.height, dark, paint.alpha, null)
                    }) null else chain.proceed()
                } != null) hooks++
        }
        if (layerReady) {
            for (type in listOf(home, hint)) {
                hooks += type.hookAllAfter("setImageDrawable") { chain, _ ->
                    (chain.thisObject as? View)?.let(::register)
                }
            }
            hooks += hint.hookAllAfter("setCurrentRotation") { chain, _ ->
                (chain.thisObject as? View)?.let(::register)
            }
            for (name in listOf("com.android.systemui.navigationbar.views.SamsungNavigationBarView",
                "com.android.systemui.navigationbar.views.NavigationBarView")) {
                val type = HookEnv.findClass(name)
                for (method in listOf("onLayout", "reorient", "onFinishInflate")) {
                    hooks += type.hookAllAfter(method) { chain, _ ->
                        (chain.thisObject as? View)?.let(::scan)
                    }
                }
            }
        }
        refresh()
        return hooks
    }

    private fun isCenter(v: View): Boolean = when (v.javaClass.name) {
        HOME -> true
        HINT -> runCatching { v.resources.getResourceEntryName(v.id) == "hint_center" }.getOrDefault(false)
        else -> false
    }

    private fun scan(v: View) {
        if (isCenter(v)) { register(v); return }
        if (v is ViewGroup) for (i in 0 until v.childCount) scan(v.getChildAt(i))
    }

    private fun register(v: View) {
        if (!isCenter(v) || Looper.myLooper() != Looper.getMainLooper()) return
        if (!states.containsKey(v)) {
            states[v] = State()
            v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) { register(view) }
                override fun onViewDetachedFromWindow(view: View) {
                    states[view]?.glass?.clear()
                    backdrop.clear()
                }
            })
        }
        fun bind(owner: View, d: Drawable?) {
            if (d is LayerDrawable && d.javaClass.name == DRAWABLE) {
                states.getOrPut(owner) { State() }
                owners[d] = WeakReference(owner)
            }
        }
        bind(v, v.background)
        bind(v, v.field("mHintDrawable") as? Drawable)
        bind(v, v.field("hintDrawable") as? Drawable)
        // Samsung's visual-indicator child keeps its native scale, translation and alpha.
        if (v is ViewGroup && v.childCount > 0) {
            val child = v.getChildAt(0)
            bind(child, child.background)
            bind(child, v.field("viDrawable") as? Drawable)
        }
    }

    @Suppress("DEPRECATION")
    private fun draw(v: View, c: Canvas, x: Float, y: Float, width: Int, height: Int,
        dark: Float, alpha: Int, drawable: Drawable?): Boolean {
        val st = states.getOrPut(v) { State() }
        val display = v.display ?: return false
        if (display.displayId != 0 || !dark.isFinite()) return false
        display.getRealSize(st.display)
        val landscape = v.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val box = PillGeometry.calculate(minOf(st.display.x, st.display.y), width, height, landscape) ?: return false
        st.rect.set(x + box.left, y + box.top, x + box.right, y + box.bottom)
        if (alpha > 0 && config.glass()) {
            val frame = backdrop.request(v, st.rect, config)
            if (!st.glass.draw(c, st.rect, config, dark, alpha, v, frame)) {
                st.glass.clear()
                st.normal.draw(c, st.rect, config, dark, alpha)
            }
        } else {
            st.glass.clear()
            st.normal.draw(c, st.rect, config, dark, alpha)
        }
        if (alpha > 0 && (config.animated() || config.glass())) {
            if (config.glass()) v.postInvalidateDelayed(1000L / config.range("glassFps", 15, 60))
            else v.postInvalidateOnAnimation()
            drawable?.invalidateSelf()
        }
        if (!logged && alpha > 0) {
            logged = true
            HookEnv.log("IosNavBar: original capsule renderer active on " + v.javaClass.simpleName)
        }
        return true
    }

    fun refresh() {
        main.post {
            config = PillConfig(Bundle().apply {
                putInt("material", ModulePrefs.float(PrefKeys.NAV_BAR_STYLE, 0f).toInt().coerceIn(0, 3))
            })
            backdrop.clear()
            states.entries.toList().forEach { (view, state) ->
                state.glass.clear()
                view.invalidate()
            }
            owners.keys.toList().forEach { it.invalidateSelf() }
        }
    }
}
