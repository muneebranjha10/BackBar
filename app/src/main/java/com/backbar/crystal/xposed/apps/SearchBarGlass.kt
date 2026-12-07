package com.backbar.crystal.xposed.apps

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.EditText
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.glass.LiquidGlassRenderer
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.ceil

/**
 * Verified Samsung search widgets. Paint after the native background, before
 * the children. Do not replace native background/blur drawables, alter text,
 * attach input listeners, read queries, or take display screenshots.
 */
internal object SearchBarGlass {
    private const val TAG = "LiquidBarSearch"
    private val main = Handler(Looper.getMainLooper())
    private var installed = false
    private var active = false
    private var recording = false
    private val hookedDraws = HashSet<Method>()
    private val watches = WeakHashMap<ViewGroup, Watch>()
    private val surfaces = WeakHashMap<ViewGroup, Surface>()
    private val diagnostics = HashSet<String>()
    private val drawing = ThreadLocal<Boolean>()
    private val known = setOf(
        "com.samsung.android.settings.homepage.SearchView",
        "com.samsung.android.settings.accessibility.base.widget.AccessibilitySearchView",
        "com.samsung.android.settings.intelligence.search.widget.EffectSearchView",
        "androidx.appcompat.widget.SearchView",
        "android.widget.SearchView",
        "com.google.android.material.search.SearchBar",
        "com.google.android.material.search.SearchView",
        "com.honeyspace.search.ui.honeypot.presentation.content.FinderSearchView",
        "com.honeyspace.ui.common.pageindicator.FinderContainer",
        "com.honeyspace.ui.honeypots.appscreen.presentation.AppsSearchBar",
        "com.honeyspace.ui.honeypots.overlayapps.presentation.OverlayAppsSearchBar",
        "com.honeyspace.ui.common.qsb.HomeSearchBar"
    )

    fun install() {
        if (installed) return
        installed = true
        refresh()
        ModulePrefs.addListener { key ->
            if (key == null || key == PrefKeys.ENABLED || key == PrefKeys.SEARCH_BARS ||
                key == PrefKeys.PERFORMANCE_MODE) refresh()
        }
        var count = 0
        known.forEach { name ->
            val type = HookEnv.findClass(name) ?: return@forEach
            type.declaredConstructors.forEach { ctor ->
                if (ctor.intercept { chain ->
                    val result = chain.proceed()
                    val host = chain.thisObject as? ViewGroup
                    if (host != null) main.post { safe { watch(host) } }
                    result
                } != null) count++
            }
        }
        // Fallback for already inflated or inherited widgets.
        Activity::class.java.findMethod("onPostResume") { it.parameterCount == 0 }?.let { method ->
            if (method.intercept { chain ->
                val result = chain.proceed()
                val activity = chain.thisObject as? Activity
                activity?.window?.decorView?.post { safe { scan(activity.window.decorView) } }
                result
            } != null) count++
        }
        Log.i(TAG, "Installed $count search discovery hooks; enabled=$active")
        HookEnv.log("SearchBarGlass: $count discovery hooks")
    }

    private fun safe(block: () -> Unit) {
        try { block() } catch (error: Throwable) {
            if (diagnostics.add(error.javaClass.name)) Log.w(TAG, "Search glass fallback", error)
        }
    }

    private fun recognized(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name in known) return true
            type = type.superclass
        }
        return false
    }

    private fun scan(root: View) {
        var budget = 1800
        fun visit(view: View) {
            if (--budget < 0 || view !is ViewGroup) return
            if (recognized(view)) watch(view)
            for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(root)
    }

    private fun watch(host: ViewGroup) {
        if (!recognized(host) || watches.containsKey(host)) return
        val watch = Watch(host)
        watches[host] = watch
        host.addOnAttachStateChangeListener(watch)
        if (host.isAttachedToWindow) watch.onViewAttachedToWindow(host)
    }

    private class Watch(private val host: ViewGroup) : View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
        private var observer: ViewTreeObserver? = null
        private var target: ViewGroup? = null

        override fun onViewAttachedToWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = host.viewTreeObserver
            observer?.addOnPreDrawListener(this)
            host.invalidate()
        }

        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            clearTarget()
            host.removeOnAttachStateChangeListener(this)
            watches.remove(host)
            // Recycler/reparented widgets can be attached again without a new ctor.
            host.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewDetachedFromWindow(v: View) = Unit
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    safe { watch(host) }
                }
            })
        }

        override fun onPreDraw(): Boolean {
            safe {
                if (!active || !host.isShown) {
                    clearTarget()
                } else {
                    val next = chooseTarget(host)
                    if (next !== target || (next != null && !surfaces.containsKey(next))) {
                        clearTarget()
                        if (next != null && installDraw(next)) {
                            target = next
                            if (!surfaces.containsKey(next)) surfaces[next] = Surface(next, host)
                            next.invalidate()
                            val key = host.javaClass.name + "/" + next.javaClass.name
                            if (diagnostics.add(key)) Log.i(TAG, "Styled search: $key")
                        }
                    }
                    target?.let { surfaces[it]?.update() }
                }
            }
            return true
        }

        fun invalidate() { host.postInvalidateOnAnimation() }
        fun reset() { clearTarget() }

        private fun clearTarget() {
            target?.let { view ->
                val surface = surfaces[view]
                if (surface?.owner === host) {
                    surfaces.remove(view)
                    surface.release()
                    view.invalidate()
                }
            }
            target = null
        }
    }

    private fun chooseTarget(host: ViewGroup): ViewGroup? {
        val density = host.resources.displayMetrics.density
        fun fits(v: ViewGroup) = v.isShown && v.width >= 64*density &&
            v.height >= 22*density && v.height <= 110*density && v.width >= v.height*1.35f
        val name = host.javaClass.name
        val fields = when {
            name == "com.samsung.android.settings.homepage.SearchView" -> listOf("searchPlate")
            name.endsWith(".EffectSearchView") -> listOf("searchPlate", "searchPlateFrame", "searchBar", "mSearchPlate")
            else -> listOf("mSearchPlateFrame", "mSearchPlateContainer", "mSearchPlate", "searchPlate", "mSearchEditFrame")
        }
        val candidates = fields.mapNotNull { host.field(it) as? ViewGroup }.filter(::fits)
        candidates.firstOrNull { it.background != null }?.let { return it }
        // Exact launcher resource names observed in its resources.arsc.
        val ids = setOf("appscreen_search_bar_container", "app_search_edit_text_container",
            "search_plate", "search_plate_frame", "search_plate_container",
            "open_search_view_toolbar_container", "finderContainer", "home_search_bar_finder")
        var count = 0
        fun find(v: ViewGroup): ViewGroup? {
            if (++count > 100) return null
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i) as? ViewGroup ?: continue
                val id = runCatching { child.resources.getResourceEntryName(child.id) }.getOrNull()
                if (id in ids && fits(child) && child.background != null) return child
                find(child)?.let { return it }
            }
            return null
        }
        // Native search containers can have a blur layer instead of a Drawable.
        return candidates.firstOrNull() ?: find(host) ?: host.takeIf(::fits)
    }

    private fun installDraw(view: ViewGroup): Boolean {
        val method = view.javaClass.findMethod("dispatchDraw") {
            it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return false
        if (!hookedDraws.add(method)) return true
        val handle = method.intercept { chain ->
            val target = chain.thisObject as? ViewGroup
            val canvas = chain.args.firstOrNull() as? Canvas
            val surface = if (target == null) null else surfaces[target]
            if (active && !recording && drawing.get() != true && surface != null &&
                canvas != null && canvas.isHardwareAccelerated) {
                drawing.set(true)
                try {
                    safe { surface.draw(canvas) }
                    chain.proceed()
                } finally { drawing.remove() }
            } else chain.proceed()
        }
        if (handle == null) hookedDraws.remove(method)
        return handle != null
    }

    private fun refresh() {
        main.post {
            active = ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
                ModulePrefs.boolean(PrefKeys.SEARCH_BARS, false)
            if (!active) {
                watches.values.toList().forEach { it.reset() }
                surfaces.values.toList().forEach { it.release() }
                surfaces.keys.toList().forEach { it.invalidate() }
                surfaces.clear()
            }
            watches.values.toList().forEach { it.invalidate() }
            Log.i(TAG,"Search bars enabled=$active")
        }
    }

    private class Surface(private val target: ViewGroup, val owner: ViewGroup) {
        private val node = RenderNode("LiquidBarSearchBackdrop")
        private val style = LiquidGlassStyle(refraction = .48f, reflection = 1.65f,
            rim = 1.65f, shadow = .45f, crystal = true, edgeScale = .45f, rimWidthScale = 1.4f)
        private var renderer: LiquidGlassRenderer? = null
        private val transform = Matrix()
        private val path = Path()
        private val rect = RectF()
        private val radii = FloatArray(4)
        private val rimRadii = FloatArray(8)
        private val location = IntArray(2)
        private var last = 0L
        private var ready = false
        private var margin = 0
        private var renderedW = 0
        private var renderedH = 0
        private var renderedX = 0
        private var renderedY = 0

        fun update() {
            if (!target.isAttachedToWindow || !target.isShown || !target.isHardwareAccelerated ||
                !target.hasWindowFocus()) { ready = false; return }
            val root = target.rootView
            // Do not sample protected windows; the ordinary native blur/rim is enough.
            val flags = (root.layoutParams as? WindowManager.LayoutParams)?.flags
            if (flags == null || flags and WindowManager.LayoutParams.FLAG_SECURE != 0) {
                ready = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val profile = ModulePrefs.float(PrefKeys.PERFORMANCE_MODE, 0f).toInt()
            val interval = when (profile) { 3 -> 200L; 2 -> 150L; 1 -> 100L; else -> 66L }
            if (now-last < interval) return
            last = now
            val width = target.width
            val height = target.height
            val density = target.resources.displayMetrics.density
            if (width <= 0 || height <= 0 || width.toLong()*height > 700_000) {
                ready = false; return
            }
            target.getLocationInWindow(location)
            margin = ceil(24*density).toInt()
            val captureWidth = width + 2*margin
            val captureHeight = height + 2*margin
            node.setPosition(0,0,captureWidth,captureHeight)
            val canvas = node.beginRecording(captureWidth,captureHeight)
            ready = false
            recording = true
            try {
                // Capture only ancestors' backgrounds and earlier overlapping siblings
                // inside this window. Never draw the target or its input subtree.
                val branch = ArrayList<Pair<ViewGroup,View>>()
                var child: View = target
                var parent = child.parent as? ViewGroup
                while (parent != null && branch.size < 24) {
                    branch.add(parent to child)
                    child = parent
                    parent = child.parent as? ViewGroup
                }
                val x0 = location[0]-margin
                val y0 = location[1]-margin
                val other = IntArray(2)
                var content = false
                var budget = 6
                for ((group, branchChild) in branch.asReversed()) {
                    group.getLocationInWindow(other)
                    val save = canvas.save()
                    canvas.translate((other[0]-x0).toFloat(),(other[1]-y0).toFloat())
                    group.background?.draw(canvas)
                    canvas.restoreToCount(save)
                    for (i in 0 until group.indexOfChild(branchChild)) {
                        if (budget <= 0) break
                        val sibling = group.getChildAt(i)
                        if (!sibling.isShown || sibling.alpha <= 0f || sibling is EditText ||
                            sibling is SurfaceView || sibling is TextureView || recognized(sibling) ||
                            sibling.z > branchChild.z || containsSearch(sibling)) continue
                        sibling.getLocationInWindow(other)
                        if (other[0]+sibling.width <= x0 || other[0] >= x0+captureWidth ||
                            other[1]+sibling.height <= y0 || other[1] >= y0+captureHeight) continue
                        val layer = canvas.save()
                        try {
                            canvas.translate((other[0]-x0).toFloat(),(other[1]-y0).toFloat())
                            sibling.draw(canvas)
                            content = true
                            budget--
                        } finally { canvas.restoreToCount(layer) }
                    }
                }
                ready = content
            } catch (error: Throwable) {
                ready = false
                if (diagnostics.add("capture:"+error.javaClass.name)) Log.w(TAG,"Local backdrop unavailable",error)
            } finally {
                recording = false
                node.endRecording()
            }
            renderedW = width
            renderedH = height
            renderedX = location[0]
            renderedY = location[1]
            // No timer/continuous capture loop: another frame is requested only
            // after a natural pre-draw has produced a usable local backdrop.
            if (ready) target.postInvalidateOnAnimation()
        }

        private fun containsSearch(view: View): Boolean {
            if (view is EditText || recognized(view)) return true
            // Reject other watched search bars in the sibling subtree, without
            // inspecting any text or query value.
            for (host in watches.keys) {
                var parent: Any? = host
                while (parent is View) {
                    if (parent === view) return true
                    parent = parent.parent
                }
            }
            return false
        }

        fun draw(canvas: Canvas) {
            val w = target.width.toFloat()
            val h = target.height.toFloat()
            if (w <= 0f || h <= 0f) return
            val density = target.resources.displayMetrics.density
            val r = h/2f
            rect.set(0f,0f,w,h)
            radii.fill(r); rimRadii.fill(r)
            path.rewind()
            path.addRoundRect(rect,r,r,Path.Direction.CW)
            target.getLocationInWindow(location)
            if (ready && renderedW == target.width && renderedH == target.height &&
                renderedX == location[0] && renderedY == location[1] && node.hasDisplayList()) {
                transform.setTranslate(-margin.toFloat(),-margin.toFloat())
                val engine = renderer ?: LiquidGlassRenderer(.85f).also { renderer = it }
                val tint = if (target.resources.configuration.uiMode and 0x30 == 0x20)
                    0x22000000 else 0x22FFFFFF
                engine.drawSource(canvas,path,node,transform,w,h,radii,tint,style,
                    alpha = .78f, blurRadius = 7*density)
            }
            // Native SemBlurInfo remains active. Add the crystal surface/rim
            // even if wallpaper or compositor layers cannot be locally sampled.
            GlassRim.draw(canvas,rect,rimRadii,density,1f,
                sheen = true, rim = 1.9f, reflection = 1.45f)
        }

        fun release() {
            ready = false
            renderer?.release()
            renderer = null
            node.discardDisplayList()
        }
    }
}
