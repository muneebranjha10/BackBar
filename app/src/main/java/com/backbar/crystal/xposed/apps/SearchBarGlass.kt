package com.backbar.crystal.xposed.apps

import android.app.Activity
import android.animation.ValueAnimator
import android.graphics.Typeface
import com.backbar.crystal.xposed.systemui.PinTypography
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.util.WeakHashMap

/** Only Samsung's expanded Finder editor. Never hook shared SearchView or result rows. */
internal object SearchBarGlass {
    private const val TAG = "LiquidBarFinder"
    private const val HOME = "com.sec.android.app.launcher"
    private const val PANEL = "com.honeyspace.search.ui.honeypot.presentation.content.FinderSearchView"
    private val main = Handler(Looper.getMainLooper())
    private var installed = false
    private var active = false
    private val watches = WeakHashMap<ViewGroup, java.lang.ref.WeakReference<Watch>>()

    fun install() {
        if (installed || android.app.Application.getProcessName() != HOME) return
        installed = true
        fun refresh() {
            main.post {
                active = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
                    ModulePrefs.boolean(PrefKeys.SEARCH_BARS,false)
                watches.keys.toList().forEach { it.invalidate() }
            }
        }
        refresh()
        ModulePrefs.addListener { if (it == null || it == PrefKeys.ENABLED || it == PrefKeys.SEARCH_BARS) refresh() }
        HookEnv.findClass(PANEL)?.declaredConstructors?.forEach { ctor ->
            ctor.intercept { chain ->
                val result = chain.proceed()
                val group = chain.thisObject as? ViewGroup
                if (group != null) main.post { safe { watch(group) } }
                result
            }
        }
        // Also discover an existing panel if the launcher inflated it before installation.
        Activity::class.java.getDeclaredMethod("onPostResume").intercept { chain ->
            val result = chain.proceed()
            val decor = (chain.thisObject as? Activity)?.window?.decorView
            decor?.post { safe { scan(decor) } }
            result
        }
    }
    private fun safe(block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.w(TAG,"Keeping native Finder",e) }
    }
    private fun scan(v: View) {
        if (v !is ViewGroup) return
        if (v.javaClass.name == PANEL) watch(v)
        else for (i in 0 until v.childCount) scan(v.getChildAt(i))
    }
    private fun watch(v: ViewGroup) {
        if (v.javaClass.name != PANEL || v.context.packageName != HOME || watches[v]?.get() != null) return
        val watch = Watch(v)
        watches[v] = java.lang.ref.WeakReference(watch)
        v.addOnAttachStateChangeListener(watch)
        if (v.isAttachedToWindow) watch.onViewAttachedToWindow(v)
    }
    private class Watch(val host: ViewGroup) : View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private var controls: FinderControls? = null
        private var observer: ViewTreeObserver? = null
        private var failed = false
        override fun onViewAttachedToWindow(v: View) {
            observer = v.viewTreeObserver
            observer?.addOnPreDrawListener(this)
            failed = false
        }
        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            clear()
        }
        private fun clear() {
            val old = controls
            controls = null
            safe { old?.release() }
        }
        override fun onPreDraw(): Boolean {
            if (!active || !host.isShown || host.alpha <= .01f) {
                clear()
                failed = false
                return true
            }
            if (failed) return true
            try {
                val d = host.resources.displayMetrics.density
                val root = host.rootView as? android.widget.FrameLayout ?: return true
                if (host.width < 220*d || host.height.toFloat() !in (38*d)..(76*d) ||
                    host.layoutDirection != View.LAYOUT_DIRECTION_LTR) {
                    clear()
                    return true
                }
                if (controls == null) {
                    val field = editor(host)?.takeIf { it.isShown } ?: return true
                    controls = FinderControls(host,field,root)
                    controls?.mount()
                }
                controls?.position()
            } catch (e: Throwable) {
                failed = true
                clear()
                Log.w(TAG,"Restored Finder",e)
            }
            return true
        }
    }
    private fun editor(v: View): EditText? {
        if (v is EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount)
            editor(v.getChildAt(i))?.let { return it }
        return null
    }

    // Keep Samsung's layout bounds and IME translation. Reserve the trailing slot
    // inside the same bounds, so constraint/centered parents cannot push X offscreen.
    private class FinderControls(val host: ViewGroup, val input: EditText,
                                 val root: android.widget.FrameLayout) {
        private val d = host.resources.displayMetrics.density
        private val size = (44*d+.5f).toInt()
        private val gap = (8*d+.5f).toInt()
        private val oldEnd = host.paddingEnd
        private val hostStart = host.paddingStart
        private val hostTop = host.paddingTop
        private val hostBottom = host.paddingBottom
        private val hiddenActions = mutableListOf<View>()
        private fun simplifyActions(group: ViewGroup) {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is ViewGroup) simplifyActions(child)
                else if (child is android.widget.ImageView && child.visibility == View.VISIBLE) {
                    val id = runCatching { child.resources.getResourceEntryName(child.id) }.getOrNull()
                    if (id in setOf("search_voice_btn","search_voice_button","search_more_btn",
                            "search_more_button","search_menu_btn","search_overflow_button")) {
                        hiddenActions.add(child)
                        child.visibility = View.GONE
                    }
                }
            }
        }
        private val oldFace = input.typeface
        private val original = host.background
        private val covers = mutableMapOf<View,Drawable>()
        private val optics = runCatching { FinderLens() }.getOrNull()
        private val buttonOptics = runCatching { FinderLens() }.getOrNull()
        private val glass = object : Drawable() {
            override fun draw(canvas: Canvas) { safe { base(canvas,host.width,host.height) } }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(filter: android.graphics.ColorFilter?) {}
            @Deprecated("legacy") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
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
                safe { buttonOptics?.draw(c,host,original,width.toFloat(),height.toFloat(),1f,(host.width-size).toFloat()) }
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
                host.invalidate()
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
            var child: View? = input
            while (child != null && child !== host) {
                val v = child
                val id = runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull()
                if (id == "search_plate" || id == "search_plate_frame") {
                    v.background?.let { covers[v] = it; v.background = null }
                }
                child = v.parent as? View
            }
            host.background = glass
            host.setPaddingRelative(hostStart,hostTop,oldEnd+size+gap,hostBottom)
            simplifyActions(host)
            input.typeface = Typeface.create(PinTypography.load(input.context,ios=true) ?: oldFace,400,false)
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
            if (host.background !== glass || !input.isAttachedToWindow) error("OEM editor changed")
            host.getLocationInWindow(a)
            root.getLocationInWindow(b)
            val left = a[0]-b[0]+host.width-size
            val top = a[1]-b[1]+(host.height-size)/2
            x.x = left.toFloat()
            x.y = top.toFloat()
            val reveal = FinderMorph.cancel(progress)
            x.alpha = host.alpha*reveal
            x.scaleX = .85f+.15f*reveal
            x.scaleY = x.scaleX
            x.isEnabled = reveal > .5f && !closing
            val start = ((host.width-size-(size+gap)*reveal).coerceAtLeast(0f)*(1f-progress)).toInt()
            if (start > 0) { val clip = Rect(start,0,host.width,host.height); if (host.clipBounds != clip) host.clipBounds = clip }
            else if (host.clipBounds != oldClip) host.clipBounds = oldClip
            x.visibility = if (reveal > 0 && left+size <= root.width && top >= 0 && input.isShown &&
                host.hasWindowFocus() && host.alpha > .1f) View.VISIBLE else View.INVISIBLE
        }
        fun base(canvas: Canvas,w: Int,h: Int) {
            val top = ((h-size)/2).coerceAtLeast(0)
            val full = w-(size+gap)*FinderMorph.cancel(progress)
            val width = FinderMorph.width(full,size.toFloat(),progress)
            val save = canvas.save()
            try {
                canvas.translate(full-width,top.toFloat())
                val height = minOf(h,size).toFloat()
                surface(canvas,fieldLens,width,height,progress)
                optics?.draw(canvas,host,original ?: covers.values.lastOrNull(),width,height,progress,full-width)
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
            if (host.background === glass) host.background = original
            host.setPaddingRelative(hostStart,hostTop,oldEnd,hostBottom)
            for (action in hiddenActions) if (action.visibility == View.GONE) action.visibility = View.VISIBLE
            for ((v,bg) in covers) if (v.background == null) v.background = bg
            input.typeface = oldFace
            optics?.release()
            buttonOptics?.release()
            input.setHintTextColor(hints)
            input.setTextColor(inks)
            if (input.compoundDrawablesRelative[0] === magnifier) {
                input.setCompoundDrawablesRelative(icons[0],icons[1],icons[2],icons[3])
                input.compoundDrawablePadding = pad
            }
        }
    }

}
