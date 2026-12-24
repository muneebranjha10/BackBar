package com.backbar.crystal.xposed.apps

import android.app.Activity
import android.animation.ValueAnimator
import android.graphics.Typeface
import com.backbar.crystal.xposed.systemui.PinTypography
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.PowerManager
import android.util.Log
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.EditText
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.glass.LiquidGlassRenderer
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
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
    private var profile = 0
    private val finderBlur = ThreadLocal<View>()
    private var recording = false
    private val hookedDraws = HashSet<Method>()
    private val watches = WeakHashMap<ViewGroup, Watch>()
    private val surfaces = WeakHashMap<ViewGroup, Surface>()
    private val diagnostics = HashSet<String>()
    private val drawing = ThreadLocal<Boolean>()
    // One UI Home 18.0.07.53, card_layout contains the section header and item_list.
    private const val RESULT_LIST = "com.honeyspace.search.ui.honeypot.presentation.content.animatable.AnimatableRecyclerView"
    private const val FINDER_MATERIAL = """
uniform float2 bounds;
uniform float phase;
uniform float dark;
uniform float result;
half4 main(float2 p) {
    float2 uv = p/bounds;
    float x = 2.*uv.x-1.;
    float y = uv.y;
    float foot = smoothstep(.34,.99,y);
    float edge = exp(-abs(.96-y)*29.);
    float sweep = exp(-pow(abs(uv.x*1.1+.2*y-1.6*phase+.16)*4.,2.));
    float3 night = mix(float3(.012,.012,.030),float3(.15,.16,.29),foot);
    float3 day = mix(float3(.99,.99,1.),float3(.72,.79,1.),foot);
    float3 ink = mix(day,night,dark);
    float a = mix(.43-.16*foot,.96-.63*foot,dark);
    float band = exp(-abs(.91-y+.028*x*x)*12.);
    float3 blue = mix(float3(.21,.42,1.),float3(.57,.71,1.),.5+.5*x);
    ink += blue*band*(.32+.46*sweep) + edge*float3(.39,.34,.29);
    ink += sweep*.13*foot;
    if (result > .5) {
        ink = mix(float3(.94,.96,1.),float3(.048,.051,.108),dark);
        ink += blue*(.09*foot+.07*sweep);
        a = mix(.43,.64,dark);
    }
    a *= smoothstep(0.,.78,phase);
    return half4(half3(clamp(ink,0.,1.)*a),half(a));
}
"""
    private val known = setOf(
        RESULT_LIST,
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
                key == PrefKeys.PERFORMANCE_MODE || key == PrefKeys.GLOBAL_GLASS_TINT) refresh()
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
        count += installFinderTint()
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
                        if (next != null && (isHome(next) || installDraw(next))) {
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

    private fun idName(view: View): String =
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("")

    private fun isFinderPill(view: View): Boolean =
        view.javaClass.name == "com.honeyspace.ui.common.pageindicator.FinderContainer" &&
            idName(view) == "finderContainer"

    private fun chooseTarget(host: ViewGroup): ViewGroup? {
        val density = host.resources.displayMetrics.density
        fun fits(v: ViewGroup): Boolean = v.isShown && v.width >= 64*density &&
            v.height >= 22*density && v.height <= 76*density && v.width >= v.height*1.7f
        val name = host.javaClass.name
        if (name == RESULT_LIST) {
            val card = host.parent as? ViewGroup ?: return null
            return card.takeIf { idName(card) == "card_layout" && idName(host) == "item_list" &&
                card.isShown && card.width > 0 && card.height > 0 }
        }
        // UYt.xml: FinderContainer is the actual WRAP_CONTENT pill; the
        // app-screen container is a MATCH_PARENT shell and must never be styled.
        if (isFinderPill(host)) return host.takeIf(::fits)
        if (name.endsWith(".FinderContainer")) return null
        val launcher = host.context.packageName == "com.sec.android.app.launcher"
        if (launcher && (name.endsWith(".AppsSearchBar") || name.endsWith(".OverlayAppsSearchBar") ||
                name.endsWith(".HomeSearchBar"))) {
            // These are hosts, not necessarily visible pill backgrounds.
            // A nested verified SearchView/FinderContainer owns its own effect.
            return null
        }
        if (launcher && name.endsWith(".FinderSearchView")) {
            // One UI Home 18 nests an AppCompat search plate over the outer
            // SearchView. Paint on the plate so its background cannot cover us.
            for (id in listOf("search_plate","search_plate_frame")) {
                val key = host.resources.getIdentifier(id,"id",host.context.packageName)
                val plate = if (key == 0) null else host.findViewById<View>(key) as? ViewGroup
                if (plate != null && fits(plate) && plate.width >= host.width*.74f &&
                    plate.background != null) return plate
            }
            if (fits(host)) return host
        }
        val fields = when {
            name == "com.samsung.android.settings.homepage.SearchView" -> listOf("searchPlate")
            name.endsWith(".EffectSearchView") -> listOf("searchPlate", "searchPlateFrame", "searchBar", "mSearchPlate")
            else -> listOf("mSearchPlate", "searchPlate", "mSearchPlateFrame", "mSearchPlateContainer", "mSearchEditFrame")
        }
        val candidates = fields.mapNotNull { host.field(it) as? ViewGroup }.filter(::fits)
        candidates.firstOrNull { it.background != null }?.let { return it }
        val ids = setOf("search_plate", "search_plate_frame", "search_plate_container",
            "app_search_edit_text_container")
        var count = 0
        fun find(v: ViewGroup): ViewGroup? {
            if (++count > 100) return null
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i) as? ViewGroup ?: continue
                if (recognized(child)) continue
                find(child)?.let { return it }
                if (idName(child) in ids && fits(child) && child.background != null) return child
            }
            return null
        }
        return candidates.firstOrNull() ?: find(host) ?:
            host.takeIf { fits(it) && it.background != null && !launcher &&
                (name == "android.widget.SearchView" || name.endsWith(".SearchBar")) }
    }

    /**
     * FinderContainer.applyBlur builds native SemBlurInfo for its own pill.
     * Keep radius/blur mode/corner radius and OEM policy intact; lighten only
     * the background tint when the existing OEM native blur call actually runs.
     */
    private fun installFinderTint(): Int {
        val type = HookEnv.findClass("com.honeyspace.ui.common.pageindicator.FinderContainer") ?: return 0
        val builder = HookEnv.findClass("android.view.SemBlurInfo\$Builder") ?: return 0
        val apply = type.findMethod("applyBlur") {
            it.parameterCount == 2 && it.parameterTypes[0] == Float::class.javaPrimitiveType &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType
        } ?: return 0
        val setColor = builder.findMethod("setBackgroundColor") {
            it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
        } ?: return 0
        val tintHook = setColor.intercept { chain ->
            val pill = finderBlur.get()
            val stock = chain.args.firstOrNull() as? Int
            if (!active || pill == null || stock == null) return@intercept chain.proceed()
            val dark = pill.resources.configuration.uiMode and 0x30 == 0x20
            val base = (Color.alpha(stock)*.42f).toInt().coerceIn(0,105)
            val alpha = (255f*GlobalGlassTint.opacity(base/255f, GlobalGlassTint.fraction(
                ModulePrefs.float(PrefKeys.GLOBAL_GLASS_TINT,0f)))).toInt().coerceIn(0,255)
            val color = if (dark) Color.argb(alpha, 12, 14, 20)
                else Color.argb(alpha, Color.red(stock), Color.green(stock), Color.blue(stock))
            chain.proceedWithArgs { it[0] = color }
        } ?: return 0
        val scopeHook = apply.intercept { chain ->
            val view = chain.thisObject as? View
            if (!active || view == null || !isFinderPill(view)) return@intercept chain.proceed()
            val old = finderBlur.get()
            finderBlur.set(view)
            try { chain.proceed() }
            finally { if (old == null) finderBlur.remove() else finderBlur.set(old) }
        }
        // Without the scoped call the builder hook is inert.
        return if (scopeHook != null) 2 else 1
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
            profile = ModulePrefs.float(PrefKeys.PERFORMANCE_MODE, 0f).toInt()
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

    private fun isHome(view: View) = view.context.packageName == "com.sec.android.app.launcher"

    private fun editor(v: View): EditText? {
        if (v is EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount)
            editor(v.getChildAt(i))?.let { return it }
        return null
    }

    // Reserve space on the native row. The close target is a sibling in
    // the decor so it remains tappable outside the clipped search plate.
    private class FinderControls(val host: ViewGroup, val input: EditText, val plate: ViewGroup,
                                 val root: android.widget.FrameLayout, val lp: ViewGroup.MarginLayoutParams) {
        private val d = host.resources.displayMetrics.density
        private val size = (44*d+.5f).toInt()
        private val gap = (8*d+.5f).toInt()
        private val oldEnd = lp.marginEnd
        private val oldWidth = lp.width
        private val hints = input.hintTextColors
        private val inks = input.textColors
        private val icons = input.compoundDrawablesRelative
        private val pad = input.compoundDrawablePadding
        private val a = IntArray(2)
        private val b = IntArray(2)
        private val dark = host.resources.configuration.uiMode and 0x30 == 0x20
        private val oldSize = input.textSize
        private val oldSpacing = input.letterSpacing
        private val oldOpacity = input.alpha
        private val oldStart = input.paddingStart
        private val oldEndPadding = input.paddingEnd
        private val oldClip = host.clipBounds
        private var progress = 0f
        private var closing = false
        private var spring: ValueAnimator? = null
        private val fieldLens = runCatching { FinderGlass(d,dark) }.getOrNull()
        private val cancelLens = runCatching { FinderGlass(d,dark) }.getOrNull()
        private val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) 0xb03a3a3c.toInt() else 0xdaf8f8fa.toInt()
        }
        private var useFallback = false
        private fun surface(c: Canvas, lens: FinderGlass?, w: Float, h: Float, opacity: Float) {
            if (w <= 0f || h <= 0f || opacity <= 0f) return
            if (lens != null && !useFallback && c.isHardwareAccelerated) {
                try {
                    lens.draw(c,w,h,opacity)
                    return
                } catch (error: Throwable) {
                    useFallback = true
                    Log.w(TAG,"Glasmio material unavailable",error)
                }
            }
            fallback.alpha = ((if (dark) 176 else 218)*opacity).toInt()
            c.drawRoundRect(0f,0f,w,h,h/2,h/2,fallback)
        }
        private val x = object : View(host.context) {
            private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.WHITE else Color.BLACK
                strokeWidth = 1.8f*d
                strokeCap = Paint.Cap.ROUND
            }
            override fun onDraw(c: Canvas) {
                surface(c,cancelLens,width.toFloat(),height.toFloat(),1f)
                val l = width*.31f
                val r = width-l
                c.drawLine(l,l,r,r,pen)
                c.drawLine(l,r,r,l,pen)
            }
        }
        private val magnifier = object : Drawable() {
            private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = if (dark) 0xb2ebebf5.toInt() else 0x94000000.toInt()
                strokeWidth = 1.45f*d
                strokeCap = Paint.Cap.ROUND
            }
            override fun draw(c: Canvas) {
                c.drawCircle(7*d,7*d,5.4f*d,pen)
                c.drawLine(11*d,11*d,15*d,15*d,pen)
            }
            override fun setAlpha(alpha: Int) { pen.alpha = alpha }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { pen.colorFilter = filter }
            @Deprecated("legacy") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        private var attached = false
        private fun dismiss() {
            if (!attached || !host.isAttachedToWindow || !host.hasWindowFocus()) return
            input.text?.clear()
            input.windowInsetsController?.hide(android.view.WindowInsets.Type.ime())
            input.clearFocus()
            var ctx = host.context
            while (ctx is android.content.ContextWrapper && ctx !is Activity) {
                val next = ctx.baseContext
                if (next === ctx) break
                ctx = next
            }
            @Suppress("DEPRECATION")
            (ctx as? Activity)?.onBackPressed()
        }
        private fun morph(close: Boolean) {
            spring?.removeAllListeners()
            spring?.cancel()
            closing = close
            val start = progress
            val end = if (close) 0f else 1f
            val animator = ValueAnimator.ofFloat(0f,1f)
            spring = animator
            animator.duration = if (ValueAnimator.areAnimatorsEnabled()) 680L else 0L
            animator.interpolator = android.view.animation.LinearInterpolator()
            animator.addUpdateListener {
                val p = FinderMorph.progress((it.animatedFraction * 680).toLong())
                progress = start+(end-start)*p
                input.alpha = oldOpacity * FinderMorph.text(progress)
                plate.invalidate()
                if (close && progress < .04f && spring === animator) {
                    spring = null
                    animator.cancel()
                    safe { dismiss() }
                    // Some launcher versions just hide the IME on Back.
                    host.postDelayed({
                        if (attached && closing && host.isShown) morph(false)
                    },180L)
                }
            }
            animator.start()
        }
        fun mount() {
            x.contentDescription = host.context.getString(android.R.string.cancel)
            x.setOnClickListener { if (!closing && attached) safe { morph(true) } }
            x.visibility = View.INVISIBLE
            root.addView(x,android.widget.FrameLayout.LayoutParams(size,size,android.view.Gravity.TOP or android.view.Gravity.LEFT))
            attached = true
            if (oldWidth > 0) lp.width = oldWidth-size-gap else lp.marginEnd = oldEnd+size+gap
            host.layoutParams = lp
            input.setHintTextColor(if (dark) 0x4debebf5 else 0x4d3c3c43)
            input.setTextColor(if (dark) Color.WHITE else Color.BLACK)
            input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,17f)
            input.letterSpacing = -.43f/17f
            morph(false)
            if (icons[0] == null && host.findViewById<View>(host.resources.getIdentifier("search_mag_icon","id",host.context.packageName))?.isShown != true) {
                magnifier.setBounds(0,0,(16*d).toInt(),(16*d).toInt())
                input.setPaddingRelative((12*d).toInt(),input.paddingTop,(12*d).toInt(),input.paddingBottom)
                input.setCompoundDrawablesRelative(magnifier,icons[1],icons[2],icons[3])
                input.compoundDrawablePadding = gap
            }
        }
        fun position() {
            if (!attached) return
            host.getLocationInWindow(a)
            root.getLocationInWindow(b)
            val left = a[0]-b[0]+host.width+gap
            val top = a[1]-b[1]+(host.height-size)/2
            x.x = left.toFloat()
            x.y = top.toFloat()
            val reveal = FinderMorph.cancel(progress)
            x.alpha = host.alpha*reveal
            x.scaleX = .85f+.15f*reveal
            x.scaleY = x.scaleX
            x.isEnabled = reveal > .5f && !closing
            val start = ((host.width-size).coerceAtLeast(0)*(1f-progress)).toInt()
            if (start > 0) host.clipBounds = Rect(start,0,host.width,host.height)
            else if (host.clipBounds != oldClip) host.clipBounds = oldClip
            x.visibility = if (reveal > 0 && left+size <= root.width && top >= 0 && input.isShown &&
                host.hasWindowFocus() && host.alpha > .1f) View.VISIBLE else View.INVISIBLE
        }
        fun base(canvas: Canvas,w: Int,h: Int) {
            val top = ((h-size)/2).coerceAtLeast(0)
            val width = FinderMorph.width(w.toFloat(),size.toFloat(),progress)
            val save = canvas.save()
            try {
                canvas.translate(w-width,top.toFloat())
                surface(canvas,fieldLens,width,(h-2*top).toFloat(),progress)
            } finally { canvas.restoreToCount(save) }
        }
        fun release() {
            if (!attached) return
            attached = false
            spring?.cancel()
            spring = null
            host.clipBounds = oldClip
            input.alpha = oldOpacity
            input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,oldSize)
            input.letterSpacing = oldSpacing
            input.setPaddingRelative(oldStart,input.paddingTop,oldEndPadding,input.paddingBottom)
            runCatching { fieldLens?.release(); cancelLens?.release() }
            root.removeView(x)
            if (lp === host.layoutParams) {
                if (oldWidth > 0) lp.width = oldWidth else lp.marginEnd = oldEnd
                host.layoutParams = lp
            }
            input.setHintTextColor(hints)
            input.setTextColor(inks)
            if (input.compoundDrawablesRelative[0] === magnifier) {
                input.setCompoundDrawablesRelative(icons[0],icons[1],icons[2],icons[3])
                input.compoundDrawablePadding = pad
            }
        }
    }

    private class Surface(private val target: ViewGroup, val owner: ViewGroup) {
        private val finder = owner.javaClass.name.endsWith(".FinderSearchView") || isFinderPill(owner)
        private val field = if (owner.javaClass.name.endsWith(".FinderSearchView")) {
            val key = owner.resources.getIdentifier("search_src_text","id",owner.context.packageName)
            (if (key == 0) null else owner.findViewById<View>(key) as? EditText) ?: editor(owner)
        } else null
        private var controls: FinderControls? = null
        private val originalFace = field?.typeface
        private val appliedFace = field?.let { input ->
            Typeface.create(PinTypography.load(input.context,ios = true) ?: originalFace,400,false)
        }
        init {
            if (appliedFace != null) field?.typeface = appliedFace
        }
        private val isResult = owner.javaClass.name == RESULT_LIST
        private val material by lazy { RuntimeShader(FINDER_MATERIAL) }
        private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val hairline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private var firstDraw = -1L
        private fun drawFinder(canvas: Canvas, width: Float, height: Float) {
            val dark = target.resources.configuration.uiMode and 0x30 == 0x20
            val now = SystemClock.uptimeMillis()
            if (firstDraw < 0) firstDraw = now
            val delay = if (isResult) 55L + (target.top*.09f).toLong().coerceIn(0L,120L) else 0L
            val t = if (ValueAnimator.areAnimatorsEnabled())
                ((now-firstDraw-delay)/440f).coerceIn(0f,1f) else 1f
            material.setFloatUniform("bounds",width,height)
            material.setFloatUniform("phase",t)
            material.setFloatUniform("dark",if (dark) 1f else 0f)
            material.setFloatUniform("result",if (isResult) 1f else 0f)
            tintPaint.shader = material
            canvas.drawPath(path,tintPaint)
            hairline.color = Color.WHITE
            hairline.alpha = (t*if (isResult) 88f else 132f).toInt()
            hairline.strokeWidth = target.resources.displayMetrics.density*.75f
            canvas.drawPath(path,hairline)
            if (t < 1f) target.postInvalidateOnAnimation()
        }

        private val node = RenderNode("LiquidBarSearchBackdrop")
        // Same crystal family as the original back gesture/launcher glass,
        // with wider optical edge and no second frosted layer.
        private val style = LiquidGlassStyle(refraction = .92f, reflection = 1.6f,
            rim = 1.65f, shadow = .7f, crystal = true, edgeScale = .72f, rimWidthScale = 1.4f)
        private val edgeStyle = style.copy(overlay = true, reflection = 1.5f, rim = 1.4f)
        private val empty = RenderNode("LiquidBarSearchCrystalEdge")
        private val edgeMatrix = Matrix()
        private val outline = Outline()
        private val outlineRect = Rect()
        private var edgeW = 0
        private var edgeH = 0
        private var renderProfile = -1
        private var renderer: LiquidGlassRenderer? = null
        private val transform = Matrix()
        private val path = Path()
        private val rect = RectF()
        private val radii = FloatArray(4)
        private val rimRadii = FloatArray(8)
        private val location = IntArray(2)
        private var last = 0L
        private var reportedFps = 0
        private var ready = false
        private var margin = 0
        private var renderedW = 0
        private var renderedH = 0
        private var renderedX = 0
        private var renderedY = 0

        private val home = isHome(target)
        private var original: Drawable? = null
        private var installed: DrawableWrapper? = null

        // Never hook the launcher's shared dispatchDraw or replay workspace
        // children. Refract the current native Finder background behind its text.
        private fun attachFinder() {
            if (installed != null) return // yield if Samsung replaces our background
            val lp = owner.layoutParams as? ViewGroup.MarginLayoutParams
            val root = owner.rootView as? android.widget.FrameLayout
            if (field != null && lp != null && root != null && owner.layoutDirection == View.LAYOUT_DIRECTION_LTR &&
                owner.width > 230*owner.resources.displayMetrics.density) {
                val chrome = FinderControls(owner,field,target,root,lp)
                runCatching { chrome.mount(); controls = chrome }.onFailure { chrome.release() }
            }
            original = target.background
            val wrapper = object : DrawableWrapper(original ?: android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)) {
                override fun draw(canvas: Canvas) {
                    if (!active || target.background !== this || !canvas.isHardwareAccelerated) {
                        super.draw(canvas)
                        return
                    }
                    val w = target.width
                    val h = target.height
                    ready = false
                    controls?.let {
                        it.base(canvas,w,h)
                        return
                    }
                    if (!isResult && original != null && w > 0 && h > 0 && w.toLong()*h <= 700_000) {
                        safe {
                            node.setPosition(0,0,w,h)
                            val layer = node.beginRecording(w,h)
                            try { super.draw(layer) } finally { node.endRecording() }
                            canvas.drawRenderNode(node)
                            target.getLocationInWindow(location)
                            renderedX = location[0]
                            renderedY = location[1]
                            renderedW = w
                            renderedH = h
                            ready = true
                        }
                    }
                    if (!ready) super.draw(canvas)
                    safe { this@Surface.draw(canvas) }
                }
            }
            installed = wrapper
            target.background = wrapper
            original?.callback = wrapper
        }

        fun update() {
            if (home) {
                attachFinder()
                controls?.position()
                return
            }
            if (isResult) return // no copying or sampling of search results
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
            val displayHz = (target.display?.refreshRate ?: 60f).toInt().coerceIn(1,120)
            val power = target.context.getSystemService(PowerManager::class.java)
            val maxFps = when (profile) { 3 -> 15; 2 -> 30; 1 -> 60; else -> 120 }
            val batteryCap = if (power?.isPowerSaveMode == true) 30 else 120
            val thermalCap = if ((power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE) 30 else 120
            val fps = minOf(displayHz,maxFps,batteryCap,thermalCap)
            // Natural display pre-draw drives updates; floor preserves 120Hz
            // vsync intervals (8.33ms). No self-sustaining invalidation loop.
            val interval = (1000L/fps).coerceAtLeast(1L)
            if (now-last < interval) return
            last = now
            if (reportedFps != fps) {
                reportedFps = fps
                Log.i(TAG,"Crystal search target cap=${fps}fps (display=${displayHz}Hz)")
            }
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
            val wasReady = ready
            val geometryChanged = renderedW != width || renderedH != height ||
                renderedX != location[0] || renderedY != location[1]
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
            // Recorded GPU nodes are referenced by the display list. Refresh
            // the target only on readiness/geometry changes, not every frame.
            if (geometryChanged || ready != wasReady) target.invalidate()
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
            val flags = (target.rootView.layoutParams as? WindowManager.LayoutParams)?.flags
            val allowed = flags != null && flags and WindowManager.LayoutParams.FLAG_SECURE == 0
            if (!allowed) return
            // Resolve the visible native outline, not the parent layout bounds.
            outline.setEmpty()
            target.outlineProvider?.getOutline(target,outline)
            val radius = if (outline.getRect(outlineRect) && outline.radius > 0f &&
                outlineRect.width() > w*.6f && outlineRect.height() > h*.5f)
                outline.radius.coerceAtMost(h/2f) else h/2f
            rect.set(0f,0f,w,h)
            if (outline.radius > 0f && outline.getRect(outlineRect) &&
                outlineRect.width() > w*.6f && outlineRect.height() > h*.5f)
                rect.set(outlineRect)
            val save = canvas.save()
            try {
                canvas.translate(rect.left,rect.top)
                val width = rect.width()
                val height = rect.height()
                if (width <= 0f || height <= 0f) return
                val r = (if (isResult) minOf(radius,width*.091f) else radius)
                    .coerceAtMost(minOf(width,height)*.5f)
                radii.fill(r); rimRadii.fill(r)
                path.rewind()
                path.addRoundRect(0f,0f,width,height,r,r,Path.Direction.CW)
                if (isResult) {
                    drawFinder(canvas,width,height)
                    return
                }
                target.getLocationInWindow(location)
                val currentProfile = profile
                if (renderProfile != currentProfile) {
                    renderer?.release()
                    renderer = null
                    renderProfile = currentProfile
                }
                val engine = renderer ?: LiquidGlassRenderer(
                    when (currentProfile) { 3 -> .50f; 2 -> .65f; 1 -> .85f; else -> 1f }
                ).also { renderer = it }
                val localReady = ready && target.hasWindowFocus() &&
                    renderedW == target.width && renderedH == target.height &&
                    renderedX == location[0] && renderedY == location[1] && node.hasDisplayList()
                val tint = if (target.resources.configuration.uiMode and 0x30 == 0x20) 0 else 0x00FFFFFF
                if (localReady) {
                    transform.setTranslate(-margin-rect.left,-margin-rect.top)
                    // No added white/black tint and no second blur pass. Refract
                    // the visible local content; retain the OEM blur beneath it.
                    engine.drawSource(canvas,path,node,transform,width,height,radii,tint,
                        style,alpha = .68f,blurRadius = 0f)
                } else {
                    // Wallpaper/compositor layers cannot be read from this
                    // RenderNode. Preserve native blur and add ONLY the actual
                    // shader's crystal edge (not a large synthetic gradient).
                    val ew = ceil(width).toInt()
                    val eh = ceil(height).toInt()
                    if (edgeW != ew || edgeH != eh || !empty.hasDisplayList()) {
                        empty.setPosition(0,0,ew,eh)
                        empty.beginRecording(ew,eh).drawColor(Color.TRANSPARENT)
                        empty.endRecording()
                        edgeW=ew;edgeH=eh
                    }
                    engine.drawSource(canvas,path,empty,edgeMatrix,width,height,radii,tint,
                        edgeStyle,alpha = .86f)
                }
                if (finder) drawFinder(canvas,width,height)
            } finally { canvas.restoreToCount(save) }
        }

        fun release() {
            controls?.release()
            controls = null
            if (installed != null && target.background === installed) target.background = original
            installed = null
            original = null
            if (appliedFace != null && field?.typeface === appliedFace) field?.typeface = originalFace
            ready = false
            renderer?.release()
            renderer = null
            node.discardDisplayList()
            empty.discardDisplayList()
        }
    }
}
