@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER", "SoonBlockedPrivateApi")
package com.backbar.crystal.xposed

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.*
import android.net.Uri
import android.view.*
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import androidx.compose.runtime.BroadcastFrameClock
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import io.github.neoruaa.glasmio.ui.NavigationTabMotion
import kotlinx.coroutines.*
import java.lang.ref.WeakReference
import kotlin.math.*

internal object TabSlots {
    fun reject(pointers: Int, dx: Float, dy: Float, y: Float, height: Int, slop: Int) =
        pointers != 1 || !dx.isFinite() || !dy.isFinite() || dy > max(slop.toFloat(),dx) ||
            y !in (-slop.toFloat())..(height+slop.toFloat())

    fun extra(phone: Boolean, count: Int, opted: Boolean, resolved: Boolean) =
        phone && count == 3 && opted && resolved
    fun index(x: Float, width: Int, count: Int, rtl: Boolean): Int {
        if (!x.isFinite() || width <= 0 || count !in 3..6) return -1
        val slot = (x / width * count).toInt().coerceIn(0, count - 1)
        return if (rtl) count - 1 - slot else slot
    }
    fun center(index: Int, step: Float, count: Int, rtl: Boolean) =
        ((if (rtl) count - 1 - index else index) + .5f) * step
    fun follow(x: Float, anchor: Float, step: Float, count: Int) =
        (x - anchor * step).coerceIn(step / 2, (count - .5f) * step)
}

internal object SamsungTabs {
    const val PHONE = "com.samsung.android.dialer"
    const val CLOCK = "com.sec.android.app.clockpackage"
    private val hosts = ArrayList<WeakReference<ViewGroup>>()
    private var installed = false
    private var phone = false
    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(if (phone) PrefKeys.PHONE_TABS else PrefKeys.CLOCK_TABS,false)

    fun install(pkg: String) {
        if (installed) return
        phone = pkg == PHONE
        val type = HookEnv.findClass(if (phone) "$PHONE.tab.view.TabLayout" else "$CLOCK.common.view.ClockTabLayout") ?: return
        val base = type.superclass ?: return
        fun watch(v: ViewGroup) {
            if (!type.isInstance(v)) return
            hosts.removeAll { it.get() == null }
            if (hosts.none { it.get() === v }) hosts.add(WeakReference(v))
            v.post { sync(v) }
        }
        // Both vendor hosts inherit their attach callback from a Material tab strip.
        base.hookAllAfter("onAttachedToWindow") { chain,_ ->
            (chain.thisObject as? ViewGroup)?.let { watch(it) }
        }
        type.hookAllAfter(if (phone) "setTabLayoutListener" else "setup") { chain,_ ->
            (chain.thisObject as? ViewGroup)?.let { watch(it) }
        }
        ModulePrefs.addListener {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                hosts.mapNotNull { it.get() }.forEach { sync(it) }
            }
        }
        installed = true
    }

    private fun sync(v: ViewGroup) {
        runCatching {
            val parent = v.parent as? FrameLayout ?: return
            if (!v.isAttachedToWindow || v.id == View.NO_ID ||
                v.resources.getResourceEntryName(v.id) != (if (phone) "tab_layout" else "tabs")) return
            val old = (0 until parent.childCount).map { parent.getChildAt(it) }
                .filterIsInstance<Bar>().firstOrNull { it.host === v }
            if (old != null) {
                if (!enabled() || !old.alive()) parent.removeView(old) else { old.refresh(); return }
            }
            if (enabled()) {
                parent.addView(Bar(v,phone), FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            }
        }.onFailure { HookEnv.log("Tab bar kept native",it) }
    }

    private class Bar(val host: ViewGroup, val dialer: Boolean) : View(host.context),
        ViewTreeObserver.OnPreDrawListener, Choreographer.FrameCallback {
        private val d = resources.displayMetrics.density
        private val access = context.getSystemService(AccessibilityManager::class.java)
        private val countMethod = host.javaClass.getMethod("getTabCount")
        private val selectedMethod = host.javaClass.getMethod("getSelectedTabPosition")
        private val choreographer = Choreographer.getInstance()
        private val clock = BroadcastFrameClock { choreographer.postFrameCallback(this@Bar) }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock +
            CoroutineExceptionHandler { _,_ -> post { disable() } })
        private var motion: NavigationTabMotion? = null
        private var strip: ViewGroup? = null
        private var count = 0
        private var nativeCount = 0
        private var active = -1
        private var rtl = false
        private var step = 0f
        private var oldHeight = 0
        private var anchor = 0f
        private var downX = 0f
        private var downY = 0f
        private var tracking = false
        private var blocked = false
        private var failed = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var requested = false
        private var shortcut: Intent? = null
        private var label = "Voicemail"
        private val box = RectF()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        private val node = RenderNode("Glasmio tab content")
        private val optics = RuntimeShader(OPTICS)
        private val radiusGradient = Matrix()
        private var gradient: LinearGradient? = null
        private var gradientNight = false
        private val dark get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            isFocusable = false
            isSaveEnabled = false
            visibility = INVISIBLE
            refresh()
        }

        @SuppressLint("DiscouragedApi")
        fun refresh() {
            shortcut = null
            requested = dialer && ModulePrefs.boolean(PrefKeys.VOICEMAIL_TAB,false)
            if (requested) {
                val pm = context.packageManager
                val samsung = Intent("com.samsung.vvmapp.action.LAUNCH_VVM", Uri.fromParts("voicemail","",null))
                    .setPackage("com.samsung.vvm")
                val att = Intent().setClassName("com.samsung.attvvm","com.samsung.attvvm.ui.VVMActivity")
                shortcut = listOfNotNull(samsung,pm.getLaunchIntentForPackage("com.samsung.vvm"),att)
                    .firstOrNull { it.resolveActivity(pm) != null }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val id = resources.getIdentifier("dialtacts_voicemail","string",PHONE)
                if (id != 0) label = resources.getString(id)
            }
            invalidate()
        }

        // Both vendors use a wrap-content FrameLayout. A MATCH_PARENT sibling
        // can force it to consume the entire display instead of the native strip.
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(resolveSize(host.measuredWidth,widthMeasureSpec),
                resolveSize(host.measuredHeight,heightMeasureSpec))
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            viewTreeObserver.addOnPreDrawListener(this)
        }
        override fun onDetachedFromWindow() {
            if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
            scope.cancel()
            choreographer.removeFrameCallback(this)
            node.discardDisplayList()
            super.onDetachedFromWindow()
        }
        override fun doFrame(frameTimeNanos: Long) {
            if (isAttachedToWindow && !failed) {
                clock.sendFrame(frameTimeNanos)
                invalidate()
            }
        }
        fun alive() = scope.isActive && !failed
        private fun disable() {
            if (failed) return
            failed = true
            visibility = INVISIBLE
            scope.cancel()
            post { (parent as? ViewGroup)?.removeView(this) }
        }
        private fun usable(): Boolean {
            if (failed || host.parent !== parent || !host.isShown || host.alpha < .98f ||
                !host.isEnabled || !isHardwareAccelerated || access?.isTouchExplorationEnabled == true ||
                width <= 0 || height <= 0 || host.width != width || host.height != height ||
                abs(host.x-x)>1f || abs(host.y-y)>1f || host.childCount != 1) return false
            val row = host.getChildAt(0) as? ViewGroup ?: return false
            val n = row.childCount
            if ((dialer && n !in 3..6) || (!dialer && n != 4)) return false
            if (countMethod.invoke(host) != n) return false
            for (i in 0 until n) {
                val tab = row.getChildAt(i)
                if (!tab.isShown || !tab.isEnabled || tab.width <= 0 || tab.height <= 0) return false
                if (tab.isDirty) invalidate()
            }
            val selected = selectedMethod.invoke(host) as? Int ?: return false
            if (selected !in 0 until n) return false
            val slots = n + if (TabSlots.extra(dialer,n,requested,shortcut!=null)) 1 else 0
            val reverse = row.getChildAt(0).left > row.getChildAt(n-1).left
            if (width < slots * 46 * d) return false
            if (strip !== row || count != slots || n != nativeCount || width.toFloat()/slots != step ||
                oldHeight != height || rtl != reverse || motion == null) {
                tracking = false
                strip = row
                nativeCount = n
                count = slots
                rtl = reverse
                oldHeight = height
                step = width.toFloat()/count
                active = selected
                motion = NavigationTabMotion(scope,false,d,center(active),step-4*d,height-8*d,
                    { null }, { _ -> }, { _, _ -> }, {}, { _, _ -> })
                invalidate()
            } else if (selected != active) {
                active = selected
                if (!tracking) settle(active)
                invalidate()
            }
            return true
        }
        private fun center(i: Int) = TabSlots.center(i,step,count,rtl)
        private fun settle(i: Int) {
            val m = motion ?: return
            if (ValueAnimator.areAnimatorsEnabled()) m.moveTo(center(i),step-4*d)
            else m.snapTo(center(i),step-4*d)
            invalidate()
        }
        override fun onPreDraw(): Boolean {
            runCatching {
                if (host.parent !== parent) { disable(); return true }
                val ok = usable()
                if (!ok && tracking) finish(-1)
                val next = if (ok) VISIBLE else INVISIBLE
                if (visibility != next) visibility = next
            }.onFailure { disable() }
            return true
        }

        private fun finish(index: Int) {
            tracking = false
            parent?.requestDisallowInterceptTouchEvent(false)
            motion?.release()
            settle(active)
            if (index !in 0 until count) return
            if (index == nativeCount) {
                shortcut?.let { runCatching { context.startActivity(it) }.onFailure { shortcut = null; invalidate() } }
            } else {
                val child = strip?.getChildAt(index) ?: return
                if (child.isShown && child.isEnabled && child.parent === strip) {
                    child.performClick()
                    // Re-read Samsung's final selection even if a click was declined.
                    invalidate()
                }
            }
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean = try {
            touch(event)
        } catch (_: Throwable) { disable(); false }
        private fun touch(e: MotionEvent): Boolean {
            val m = motion ?: return false
            val i = TabSlots.index(e.x,width,count,rtl)
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                if (!isShown || !host.isShown || i < 0 || !host.isEnabled) return false
                downX=e.x; downY=e.y
                tracking=true; blocked=false
                anchor=((e.x-center(i))/step).coerceIn(-.5f,.5f)
                if (ValueAnimator.areAnimatorsEnabled()) m.press()
                settle(i)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            if (!tracking) return false
            val dx = abs(e.x-downX)
            val dy = abs(e.y-downY)
            if (TabSlots.reject(e.pointerCount,dx,dy,e.y,height,slop))
                blocked = true
            when (e.actionMasked) {
                MotionEvent.ACTION_CANCEL -> finish(-1)
                MotionEvent.ACTION_UP -> finish(if (blocked || !host.isShown || !host.isEnabled) -1 else i)
                MotionEvent.ACTION_MOVE -> if (!blocked && dx > slop) {
                    val cx = TabSlots.follow(e.x,anchor,step,count)
                    if (ValueAnimator.areAnimatorsEnabled()) m.moveTo(cx,step-4*d,true)
                    else { m.snapTo(cx,step-4*d); invalidate() }
                } else if (blocked) finish(-1)
            }
            return true
        }

        private fun record(row: ViewGroup) {
            node.setPosition(0,0,width,height)
            val canvas = node.beginRecording()
            try {
                for (i in 0 until nativeCount) {
                    val child = row.getChildAt(i)
                    val scale = min(1f,(step-2*d)/child.width)
                    canvas.save()
                    canvas.translate(center(i),height*.5f)
                    canvas.scale(scale,scale)
                    canvas.translate(-child.width*.5f,-child.height*.5f)
                    child.draw(canvas)
                    canvas.restore()
                }
                if (nativeCount < count) {
                    val cx = center(nativeCount)
                    val y = height*.36f
                    val radius = minOf(6*d,height*.105f)
                    ink.color = if (dark) Color.WHITE else 0xff172332.toInt()
                    ink.style=Paint.Style.STROKE
                    ink.strokeWidth=1.8f*d
                    for (sign in intArrayOf(-1,1)) canvas.drawCircle(cx+sign*radius*1.6f,y,radius,ink)
                    canvas.drawLine(cx-radius*1.6f,y+radius,cx+radius*1.6f,y+radius,ink)
                    ink.style=Paint.Style.FILL
                    ink.textAlign=Paint.Align.CENTER
                    ink.textSize=minOf(11*d,height*.22f)
                    ink.textSize*=min(1f,(step-4*d)/ink.measureText(label).coerceAtLeast(1f))
                    canvas.drawText(label,cx,height*.81f,ink)
                }
            } finally { node.endRecording() }
        }

        override fun onDraw(canvas: Canvas) {
            val m=motion ?: return
            val row=strip ?: return
            if (!canvas.isHardwareAccelerated || failed) return
            val save=canvas.save()
            try {
                val p=m.pressProgress.coerceIn(0f,1f)
                val cx=m.centerPx+m.flexOffsetPx
                val cy=height*.5f
                val rx=m.widthPx*.5f*m.scaleX*(1f+.055f*p)
                val ry=(cy-4*d)*m.scaleY*(1f+.12f*p)
                if (rx <= 0 || ry <= 0 || !cx.isFinite()) return
                record(row)
                optics.setFloatUniform("center",cx,cy)
                optics.setFloatUniform("halfSize",rx,ry)
                optics.setFloatUniform("lift",p)
                node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(optics,"content"))
                val night=dark
                box.set(0f,0f,width.toFloat(),height.toFloat())
                ink.style=Paint.Style.FILL
                ink.color=if(night) 0xff191b21.toInt() else 0xfff5f6fa.toInt()
                canvas.drawRoundRect(box,cy,cy,ink)
                box.set(cx-rx,cy-ry,cx+rx,cy+ry)
                if (gradient == null || night != gradientNight) {
                    gradientNight = night
                    gradient = LinearGradient(0f,0f,0f,1f,
                        if (night) intArrayOf(0xff8994a4.toInt(),0xff464e59.toInt(),0xff323943.toInt(),0xff596675.toInt())
                        else intArrayOf(Color.WHITE,0xfffdfdff.toInt(),0xffdee5ef.toInt(),0xfff9fcff.toInt()),
                        floatArrayOf(0f,.09f,.84f,1f),Shader.TileMode.CLAMP)
                }
                radiusGradient.setScale(1f,box.height())
                radiusGradient.postTranslate(0f,box.top)
                gradient?.setLocalMatrix(radiusGradient)
                ink.shader=gradient
                canvas.drawRoundRect(box,ry,ry,ink)
                ink.shader=null
                ink.style=Paint.Style.STROKE
                ink.strokeWidth=max(1f,d*.65f)
                ink.color=if(night) 0x69ffffff else 0xdfffffff.toInt()
                canvas.drawRoundRect(box,ry,ry,ink)
                canvas.drawRenderNode(node)
            } catch (_: Throwable) { disable() }
            finally { canvas.restoreToCount(save) }
        }
    }

    private const val OPTICS = """
uniform shader content;
uniform float2 center;
uniform float2 halfSize;
uniform float lift;
half4 main(float2 p) {
    float2 q = p-center;
    float r = min(halfSize.x,halfSize.y);
    float2 a = abs(q)-halfSize+r;
    float depth = r-length(max(a,0.))-min(max(a.x,a.y),0.);
    float edge = smoothstep(0.,max(1.,r*.68),depth);
    float2 v = q / max(halfSize,float2(1.));
    float bevel = smoothstep(0.,2.,depth)*(1.-edge);
    float2 ray = p-q*(.138*lift*edge)-v*(.055*r*bevel);
    half4 color = content.eval(ray);
    float shine = lift * bevel * (.08+.13*abs(v.x-v.y));
    return half4(mix(float4(color),float4(1.),shine));
}
"""
}
