package com.backbar.crystal.xposed.navbar

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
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

/** Original NavBar 0.9.3 drawable replacement, with reversible native geometry. */
internal object IosNavBar {
    private const val PREFIX = "com.android.systemui.navigationbar.gestural."
    private const val HOME = PREFIX + "NavigationHandle"
    private const val HINT = PREFIX + "NavigationHintHandle"
    private const val DRAWABLE = PREFIX + "GestureHintDrawable"
    private val main = Handler(Looper.getMainLooper())
    private val backdrop = NavBackdrop()
    private var config = PillConfig(null)
    private var contrastReady = false
    private var logged = false
    private var nativeCanvasHook=false
    private var coverDragUntil=0L
    private val restoreCoverPill=Runnable { setHomeCoverDragging(false) }

    /** Refuse a moving-pill handoff on an unrecognized OEM handle. */
    fun canHandoffCoverPill():Boolean {
        if(!enabled())return false
        fun visible(v:View)=v.isAttachedToWindow && v.isShown &&
            v.windowVisibility==View.VISIBLE && v.display?.displayId==0 &&
            v.width>0 && v.height>0
        if(visuals.entries.any { (layer,visual) ->
            val owner=visual.owner.get()
            owner!=null && visible(owner) && layer.numberOfLayers==2 &&
                layer.getDrawable(0)===visual.primary && layer.getDrawable(1)===visual.secondary
        })return true
        return nativeCanvasHook && states.keys.any {
            it.javaClass.name==HOME && visible(it) && it.background !is LayerDrawable &&
                it.field("mPaint") is Paint
        }
    }

    // Hide only our drawing, not the handle view, hit region, or navigation service.
    fun setHomeCoverDragging(dragging:Boolean) {
        if(Looper.myLooper()!=Looper.getMainLooper()) { main.post {setHomeCoverDragging(dragging)};return }
        val was=coverDragUntil>SystemClock.uptimeMillis()
        coverDragUntil=if(dragging) SystemClock.uptimeMillis()+1200L else 0L
        main.removeCallbacks(restoreCoverPill)
        if(dragging) main.postDelayed(restoreCoverPill,1200L)
        if(was!=dragging || !dragging) {
            states.keys.toList().forEach {it.invalidate()}
            visuals.values.toList().forEach {it.primary.invalidateSelf()}
        }
    }

    private class State {
        val normal = PillPainter()
        val glass = GlassPainter()
        val rect = RectF()
        val display = Point()
        var pending = false
    }
    private data class NativeLayer(val drawable: Drawable, val width: Int, val height: Int,
        val gravity: Int, val left: Int, val top: Int, val right: Int, val bottom: Int,
        val start: Int, val end: Int)
    private class Visual(val owner: WeakReference<View>, val original: List<NativeLayer>,
        val paddingMode: Int, val primary: PillDrawable, val secondary: GradientDrawable,
        var dark: Float, val width: Int, val height: Int, val margin: Int)
    private val states = WeakHashMap<View, State>()
    private val visuals = WeakHashMap<LayerDrawable, Visual>()
    private fun enabled() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR, false)

    fun install(): Int {
        val home = HookEnv.findClass(HOME)
        val hint = HookEnv.findClass(HINT)
        val drawable = HookEnv.findClass(DRAWABLE)
        var hooks = 0
        val contrastHooks = drawable.hookAllAfter("setDarkIntensity") { chain, _ ->
            val layer = chain.thisObject as? LayerDrawable ?: return@hookAllAfter
            val visual = visuals[layer] ?: return@hookAllAfter
            if (!enabled()) { restore(layer, visual); return@hookAllAfter }
            val dark = (chain.args.firstOrNull() as? Number)?.toFloat() ?: return@hookAllAfter
            if (!dark.isFinite()) return@hookAllAfter
            visual.dark = dark.coerceIn(0f, 1f)
            visual.primary.dark = visual.dark
            // Original NavBar uses one capsule, instead of overlapping light/dark layers.
            visual.primary.alpha = 255
            visual.secondary.alpha = 0
            visual.primary.invalidateSelf()
        }
        contrastReady = contrastHooks > 0
        hooks += contrastHooks
        // Independent canvas route for the stock NavigationHandle implementation.
        home?.declaredMethods?.firstOrNull { it.name == "onDraw" &&
            it.parameterTypes.contentEquals(arrayOf(Canvas::class.java)) }?.let { method ->
            if (method.intercept { chain ->
                    val v = chain.thisObject as? View ?: return@intercept chain.proceed()
                    if (enabled() && coverPillHidden(v) && v.background !is LayerDrawable) return@intercept null
                    if (!enabled() || !v.isAttachedToWindow || !v.isShown || v.background is LayerDrawable)
                        return@intercept chain.proceed()
                    val c = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                    val paint = v.field("mPaint") as? Paint ?: return@intercept chain.proceed()
                    val radius = v.field("mRadius") as? Float
                    if (radius != null && radius <= 0f) return@intercept chain.proceed()
                    val dark = (v.field("mDarkIntensity") as? Float)
                        ?: (1f - (0.2126f * Color.red(paint.color) + 0.7152f * Color.green(paint.color) +
                            0.0722f * Color.blue(paint.color)) / 255f)
                    if (Guard.run("IosNavBar.canvas", false) { drawCanvas(v, c, dark, paint.alpha) })
                        null else chain.proceed()
                } != null) {hooks++;nativeCanvasHook=true}
        }
        // Install discovery independently from drawing/contrast hook availability.
        for (type in listOf(home, hint)) {
            hooks += type.hookAllAfter("setImageDrawable") { chain, _ ->
                (chain.thisObject as? View)?.let(::register)
            }
            hooks += type.hookAllAfter("setDarkIntensity") { chain, _ ->
                (chain.thisObject as? View)?.let(::register)
            }
        }
        hooks += hint.hookAllAfter("setCurrentRotation") { chain, _ ->
            (chain.thisObject as? View)?.let(::register)
        }
        for (name in listOf("com.android.systemui.navigationbar.views.SamsungNavigationBarView",
            "com.android.systemui.navigationbar.views.NavigationBarView")) {
            val type = HookEnv.findClass(name)
            for (method in listOf("onLayout", "reorient", "onFinishInflate", "onAttachedToWindow",
                "updateCurrentView", "updateIconsAndHints", "updateHintVisibility", "reInflateNavBarLayout")) {
                hooks += type.hookAllAfter(method) { chain, _ ->
                    val v = chain.thisObject as? View ?: return@hookAllAfter
                    scan(v)
                    if (method != "onLayout") v.post { scan(v) }
                }
            }
        }
        HookEnv.log("IosNavBar: drawable contrast=$contrastReady, discovery and canvas hooks=$hooks")
        refresh()
        return hooks
    }

    private fun isCenter(v: View): Boolean = when (v.javaClass.name) {
        HOME -> true
        HINT -> runCatching { v.resources.getResourceEntryName(v.id) == "hint_center" }.getOrDefault(false)
        else -> false
    }

    private fun scan(v: View) {
        if (Looper.myLooper() != Looper.getMainLooper()) { v.post { scan(v) }; return }
        if (isCenter(v)) { register(v); return }
        if (v is ViewGroup) for (i in 0 until v.childCount) scan(v.getChildAt(i))
    }

    private fun register(v: View) {
        if (!isCenter(v) || Looper.myLooper() != Looper.getMainLooper()) return
        val state = states.getOrPut(v) {
            HookEnv.log("IosNavBar: discovered " + v.javaClass.simpleName)
            v.addOnLayoutChangeListener { view, l, t, r, b, ol, ot, or, ob ->
                if (l != ol || t != ot || r != or || b != ob) register(view)
            }
            v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) { register(view) }
                override fun onViewDetachedFromWindow(view: View) {
                    states[view]?.glass?.clear()
                    backdrop.clear()
                }
            })
            State()
        }
        if (state.pending) return
        state.pending = true
        v.post {
            state.pending = false
            Guard.run("IosNavBar.apply", Unit) { apply(v, state) }
        }
    }

    @Suppress("DEPRECATION")
    private fun apply(v: View, state: State) {
        if (!enabled() || !v.isAttachedToWindow || v.width <= 0 || v.height <= 0 || v.width < v.height) return
        val display = v.display ?: return
        if (display.displayId != 0) return
        display.getRealSize(state.display)
        val landscape = v.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val box = PillGeometry.calculate(minOf(state.display.x, state.display.y), v.width, v.height, landscape) ?: return
        val w = (box.right - box.left).toInt()
        val h = (box.bottom - box.top).toInt()
        val margin = v.height - box.bottom.toInt()
        fun bind(owner: View, candidate: Drawable?) {
            val layer = candidate as? LayerDrawable ?: return
            if (layer.javaClass.name != DRAWABLE || layer.numberOfLayers != 2) return
            style(layer, owner, w, h, margin)
        }
        bind(v, v.background)
        bind(v, v.field("mHintDrawable") as? Drawable)
        bind(v, v.field("hintDrawable") as? Drawable)
        if (v is ViewGroup && v.childCount > 0) {
            val child = v.getChildAt(0)
            bind(child, child.background)
            bind(child, v.field("viDrawable") as? Drawable)
        }
        v.invalidate()
    }

    private fun style(layer: LayerDrawable, owner: View, w: Int, h: Int, margin: Int) {
        if (!contrastReady || w <= 0 || h <= 0) return
        val existing = visuals[layer]
        if (existing != null) {
            if (layer.getDrawable(0) === existing.primary &&
                layer.getDrawable(1) === existing.secondary) {
                if (existing.width == w && existing.height == h && existing.margin == margin) {
                    existing.primary.invalidateSelf()
                    return
                }
                restore(layer, existing)
            } else {
                visuals.remove(layer)
                existing.primary.stop()
            }
        }
        val original = (0..1).map { i ->
            NativeLayer(layer.getDrawable(i) ?: return, layer.getLayerWidth(i), layer.getLayerHeight(i),
                layer.getLayerGravity(i), layer.getLayerInsetLeft(i), layer.getLayerInsetTop(i),
                layer.getLayerInsetRight(i), layer.getLayerInsetBottom(i),
                layer.getLayerInsetStart(i), layer.getLayerInsetEnd(i))
        }
        val dark = existing?.dark ?: (original[1].drawable.alpha / 255f)
        val primary = PillDrawable(owner).apply {
            this.dark = dark
            setColor(Color.WHITE)
            cornerRadius = h / 2f
            setSize(w, h)
            alpha = 255
        }
        val secondary = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = h / 2f
            setSize(w, h)
            alpha = 0
        }
        val visual = Visual(WeakReference(owner), original, layer.paddingMode,
            primary, secondary, dark, w, h, margin)
        visuals[layer] = visual
        try {
            layer.paddingMode = LayerDrawable.PADDING_MODE_STACK
            for (i in 0..1) {
                layer.setDrawable(i, if (i == 0) primary else secondary)
                layer.setLayerGravity(i, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                layer.setLayerInset(i, 0, 0, 0, margin)
                layer.setLayerWidth(i, w)
                layer.setLayerHeight(i, h)
            }
            recalc(layer)
            if (!logged) {
                logged = true
                HookEnv.log("IosNavBar: original Samsung drawable capsule APPLIED ${w}x${h}")
            }
        } catch (t: Throwable) {
            restore(layer, visual)
            throw t
        }
    }

    private fun recalc(layer: LayerDrawable) {
        val bounds = Rect(layer.bounds)
        if (!bounds.isEmpty) {
            layer.setBounds(0, 0, 0, 0)
            layer.bounds = bounds
        }
        layer.invalidateSelf()
    }

    private fun restore(layer: LayerDrawable, visual: Visual) {
        visuals.remove(layer)
        visual.primary.stop()
        for ((i, native) in visual.original.withIndex()) {
            // Don't overwrite an OEM drawable that has since been replaced.
            val expected = if (i == 0) visual.primary else visual.secondary
            if (layer.getDrawable(i) !== expected) continue
            layer.setDrawable(i, native.drawable)
            layer.setLayerWidth(i, native.width)
            layer.setLayerHeight(i, native.height)
            layer.setLayerGravity(i, native.gravity)
            layer.setLayerInset(i, native.left, native.top, native.right, native.bottom)
            if (native.start != Int.MIN_VALUE || native.end != Int.MIN_VALUE)
                layer.setLayerInsetRelative(i, native.start, native.top, native.end, native.bottom)
            native.drawable.alpha = if (i == 0) ((1f - visual.dark) * 255f).toInt()
                else (visual.dark * 255f).toInt()
        }
        layer.paddingMode = visual.paddingMode
        recalc(layer)
    }

    private class PillDrawable(view: View) : GradientDrawable() {
        private val owner = WeakReference(view)
        private val normal = PillPainter()
        private val glass = GlassPainter()
        private val rect = RectF()
        private val frame = Runnable { invalidateSelf() }
        var dark = 0f

        override fun draw(canvas: Canvas) {
            val v = owner.get()
            if (v == null || !enabled()) {
                stop()
                super.draw(canvas)
                return
            }
            rect.set(bounds)
            drawMaterial(v, canvas, rect, normal, glass, dark, alpha)
            unscheduleSelf(frame)
            if ((config.animated() || config.glass()) && alpha > 0 && isVisible &&
                v.isShown && v.windowVisibility == View.VISIBLE) {
                scheduleSelf(frame, SystemClock.uptimeMillis() +
                    if (config.glass()) 1000L / config.range("glassFps", 15, 60) else 16L)
            }
        }
        fun stop() { unscheduleSelf(frame); glass.clear() }
    }

    @Suppress("DEPRECATION")
    private fun drawCanvas(v: View, c: Canvas, dark: Float, alpha: Int): Boolean {
        if (!dark.isFinite()) return false
        val st = states.getOrPut(v) { State() }
        val display = v.display ?: return false
        if (display.displayId != 0) return false
        display.getRealSize(st.display)
        val landscape = v.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val box = PillGeometry.calculate(minOf(st.display.x, st.display.y), v.width, v.height, landscape) ?: return false
        st.rect.set(box.left, box.top, box.right, box.bottom)
        drawMaterial(v, c, st.rect, st.normal, st.glass, dark, alpha)
        if (alpha > 0 && (config.animated() || config.glass())) {
            if (config.glass()) v.postInvalidateDelayed(1000L / config.range("glassFps", 15, 60))
            else v.postInvalidateOnAnimation()
        }
        if (!logged && alpha > 0) {
            logged = true
            HookEnv.log("IosNavBar: original canvas capsule APPLIED")
        }
        return true
    }

    private fun coverPillHidden(v:View)=coverDragUntil>SystemClock.uptimeMillis() && v.display?.displayId==0 &&
        v.context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked==false

    private fun drawMaterial(v: View, c: Canvas, rect: RectF, normal: PillPainter,
        glass: GlassPainter, dark: Float, alpha: Int) {
        if (coverPillHidden(v)) return
        if (alpha > 0 && config.glass()) {
            val frame = backdrop.request(v, rect, config)
            if (glass.draw(c, rect, config, dark, alpha, v, frame)) return
        }
        glass.clear()
        normal.draw(c, rect, config, dark, alpha)
    }

    /** Only suppress the keyguard fallback if a real visible native capsule is present. */
    fun hasVisibleBottomHandle(screenBottom: Int, density: Float): Boolean {
        for (v in states.keys.toList()) {
            if (!isCenter(v) || !v.isAttachedToWindow || !v.isShown ||
                v.windowVisibility != View.VISIBLE || v.display?.displayId != 0 ||
                v.width <= 0 || v.height <= 0) continue
            var ancestor: View? = v
            var visible = true
            while (ancestor != null) {
                if (ancestor.alpha <= .01f || ancestor.visibility != View.VISIBLE) {
                    visible = false; break
                }
                ancestor = ancestor.parent as? View
            }
            if (!visible) continue
            val xy = IntArray(2)
            v.getLocationOnScreen(xy)
            if (kotlin.math.abs(xy[1] + v.height - screenBottom) > 48f * density) continue
            val layer = listOf(v.background, v.field("mHintDrawable") as? Drawable,
                v.field("hintDrawable") as? Drawable).filterIsInstance<LayerDrawable>()
                .firstOrNull { it.javaClass.name == DRAWABLE }
            if (layer != null && layer.isVisible && !layer.bounds.isEmpty && layer.alpha > 0 &&
                (0 until layer.numberOfLayers).any { i ->
                    val d = layer.getDrawable(i)
                    d != null && d.isVisible && d.alpha > 0 && !d.bounds.isEmpty
                }) return true
            val p = v.field("mPaint") as? Paint
            if (v.javaClass.name == HOME && layer == null && p != null && p.alpha > 0 &&
                ((v.field("mRadius") as? Float) ?: 0f) > 0f) return true
        }
        return false
    }

    fun refresh() {
        main.post {
            config = PillConfig(Bundle().apply {
                putInt("material", ModulePrefs.float(PrefKeys.NAV_BAR_STYLE, 0f).toInt().coerceIn(0, 3))
            })
            backdrop.clear()
            if (!enabled()) {
                visuals.entries.toList().forEach { (layer, visual) ->
                    Guard.run("IosNavBar.restore", Unit) { restore(layer, visual) }
                }
                logged = false
            }
            states.keys.toList().forEach { v ->
                states[v]?.glass?.clear()
                register(v)
                v.invalidate()
            }
            visuals.values.toList().forEach { it.primary.invalidateSelf() }
            HookEnv.log("IosNavBar: enabled=${enabled()}, style=${config.style()}, discovered=${states.size}, styled=${visuals.size}")
        }
    }
}
