package com.backbar.crystal.xposed.bixby

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.RuntimeShader
import android.os.PowerManager
import android.os.SystemClock
import android.view.*
import android.widget.FrameLayout
import com.backbar.crystal.assistant.*
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.ReportContract
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import kotlin.math.*

/** Only Samsung's compact assistant window. No power events, mic or transcript hooks. */
internal object BixbyGlass {
    private const val REPLY_INK = """
uniform shader resultLayer;
uniform float panelWidth;
uniform float reveal;
half4 main(float2 p) {
    half4 s = resultLayer.eval(p);
    if (s.a < .001 || reveal <= 0.0) return half4(0.0);
    float3 c = float3(s.rgb) / float(s.a);
    // The short grey drag handle sits in the middle of the top gutter.
    if (abs(p.x - panelWidth*.5) < panelWidth*.084 && p.y < panelWidth*.046
        && max(c.r,c.g) < .57) return half4(0.0);
    // The observed One UI panel is deep navy. Preserve bright glyphs,
    // action icons and non-blue content, including anti-aliased edges.
    float navy = smoothstep(.045,.15,c.b-max(c.r,c.g))
        * (1.0-smoothstep(.43,.64,c.b));
    float paper = (1.0-smoothstep(.095,.29,max(c.r,c.g))) * navy;
    return s * half(reveal * (1.0-paper));
}
"""
    private const val WINDOW = "com.samsung.android.bixby.agent.mainui.main.flexible.view.FlexibleWindow"
    private var active: Session? = null
    private var pending = WeakReference<ViewGroup>(null)
    private var warned = false

    fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.BIXBY_GLASS,false)

    fun install() {
        val window = HookEnv.findClass(WINDOW) ?: return HookEnv.log("Bixby compact window unavailable")
        val modelType = window.findMethod("getViewModel") { it.parameterCount == 0 }?.returnType
        val readState = modelType?.findMethod("j") {
            it.parameterCount == 0 && it.returnType.name == "ks.h" && it.returnType.isEnum
        } ?: return HookEnv.log("Bixby version has different compact UI states")
        window.hookAllAfter("onAttachedToWindow") { c,_ ->
            (c.thisObject as? ViewGroup)?.let { request(it,readState) }
        }
        window.hookAllAfter("t") { c,_ ->
            (c.thisObject as? ViewGroup)?.let { request(it,readState) }
        }
        window.hookAllBefore("onDetachedFromWindow") { c ->
            (c.thisObject as? ViewGroup)?.let { dismiss(it,true) }
        }
        window.hookAllBefore("m") { c ->
            (c.thisObject as? ViewGroup)?.let { dismiss(it,false) }
        }
        ModulePrefs.addListener {
            if (!enabled()) {
                pending.clear()
                active?.stop()
            }
        }
        HookEnv.log("Bixby compact glass hooks installed")
    }

    private fun dismiss(host: ViewGroup, detached: Boolean) {
        if (pending.get() === host) pending.clear()
        if (active?.window === host) active?.stop(!detached)
    }
    private fun request(window: ViewGroup, readState: Method) {
        if (!enabled()) return
        if (active?.window === window) {
            if (active?.closing == true) active?.stop() else return
        }
        val token = WeakReference(window)
        pending = token
        window.post {
            if (pending !== token || token.get() == null || !enabled() || !window.isAttachedToWindow) return@post
            pending.clear()
            runCatching {
                val model = window.call("getViewModel") ?: return@post
                val dim = window.part("flexible_dim_background") as? FrameLayout ?: return@post
                val area = dim.part("flexible_result_area") ?: return@post
                val content = dim.part("flexible_content_area") as? ViewGroup ?: return@post
                if (area.parent !== content || content.parent !== dim) return@post
                active?.stop()
                val session = Session(window,dim,content,area,model,readState)
                active = session
                session.run()
            }.onFailure { report(it) }
        }
    }

    private fun report(t: Throwable) {
        if (!warned) HookEnv.log("Compact glass stopped, using Samsung window",t)
        warned = true
    }
    @SuppressLint("DiscouragedApi")
    private fun View.part(name: String): View? {
        val id = resources.getIdentifier(name,"id",ReportContract.BIXBY)
        return if (id == 0) null else findViewById<View>(id)
    }

    private class Session(
        val window: ViewGroup, val dim: FrameLayout, content: ViewGroup, val area: View,
        val model: Any, val readState: Method
    ) : Runnable, ViewTreeObserver.OnPreDrawListener {
        private val surface = BixbySurface(window.context)
        private val route = BixbyStages()
        private val power = window.context.getSystemService(PowerManager::class.java)
        private val keyguard = window.context.getSystemService(KeyguardManager::class.java)
        private val started = SystemClock.uptimeMillis()
        private var lastLease = -1L
        private val placement = Placement(content,area)
        private val anchor = IntArray(2)
        private var attached = false
        var closing = false
            private set
        private var answering = false
        private var unmatchedSince = -1L
        private var idleSince = -1L
        private val reveal = Runnable { stop() }

        override fun run() {
            if (active !== this || closing) return
            runCatching {
                val now = SystemClock.uptimeMillis()
                if (!window.isAttachedToWindow || power?.isInteractive != true ||
                    keyguard?.isKeyguardLocked != false || window.display?.displayId != 0 ||
                    !enabled()) return stop()
                if (!dim.isShown || dim.width == 0 || window.windowVisibility != View.VISIBLE) {
                    if (now-started < 400L) return schedule(24L)
                    return stop()
                }
                if (dim.width >= dim.height || dim.width < window.rootView.width*.93f ||
                    window.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return stop()
                if (!attached) {
                    surface.failure = { stop() }
                    dim.addView(surface,0,FrameLayout.LayoutParams(-1,(dim.width*1.16f).roundToInt()))
                    attached = true
                    dim.viewTreeObserver.addOnPreDrawListener(this)
                }
                val state = (readState.invoke(model) as? Enum<*>)?.name ?: return stop()
                val phase = model.field("D0")?.javaClass?.simpleName.orEmpty()
                val result = area.isShown && area.alpha > .04f && area.width>0 && area.height>0
                if (!result && (state == "NONE" || state == "IDLE")) {
                    if (idleSince < 0L) idleSince = now
                    if (now-idleSince > 1180L) return stop(true)
                } else idleSince = -1L
                val stage = route.update(state,phase,result,now)
                answering = stage == Stage.ANSWER
                // Unknown Samsung state: never leave a real result hidden indefinitely.
                if (result && !answering && state != "LISTENING") {
                    if (unmatchedSince < 0L) unmatchedSince = now
                    if (now-unmatchedSince > 1200L) return stop()
                } else unmatchedSince = -1L
                if (!placement.applyFrame(dim,answering)) return stop()
                surface.visibility = View.VISIBLE
                surface.show(stage,if (answering) placement.height(dim) else .52f,now)
                if (stage == Stage.LISTENING) {
                    if (lastLease < 0 || now-lastLease > 1200L) {
                        dim.getLocationOnScreen(anchor)
                        HomeLens.send(window.context,true,now,anchor[1].coerceIn(0,dim.width/4))
                        lastLease = now
                    }
                } else releaseLens()
                schedule(if (answering) 85L else 40L)
            }.onFailure { report(it); stop() }
        }
        private fun schedule(ms: Long) {
            window.removeCallbacks(this)
            window.postDelayed(this,ms)
        }
        override fun onPreDraw(): Boolean {
            if (active === this && !closing) {
                val ok = runCatching { placement.applyFrame(dim,answering) }
                    .onFailure { report(it) }.getOrDefault(false)
                if (!ok) {
                    placement.restore()
                    surface.visibility = View.INVISIBLE
                    window.removeCallbacks(reveal)
                    window.post(reveal)
                }
            }
            return true
        }
        private fun releaseLens() {
            if (lastLease < 0) return
            lastLease = -1L
            HomeLens.send(window.context,false,SystemClock.uptimeMillis())
        }
        fun stop(animate: Boolean = false) {
            if (active !== this) return
            window.removeCallbacks(this)
            releaseLens()
            answering = false
            if (animate && surface.visibility == View.VISIBLE && !closing && attached && dim.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
                runCatching { placement.applyFrame(dim,false) }
                closing = true
                surface.show(Stage.CLOSED)
                window.postDelayed(reveal,185L)
                return
            }
            runCatching { placement.restore() }
            active = null
            surface.failure = null
            window.removeCallbacks(reveal)
            runCatching {
                if (dim.viewTreeObserver.isAlive) dim.viewTreeObserver.removeOnPreDrawListener(this)
                if (surface.parent === dim) dim.removeView(surface)
            }
        }
    }

    /** Keep the native card and its real hit targets together. Never reparent the WebView. */
    private class Placement(val content: ViewGroup, val area: View) {
        // Offset real bounds so touch dispatch follows the card. Samsung can
        // lay children out again between frames, so never accumulate deltas.
        private class Shift(val view: View, val horizontal: Boolean) {
            private var before = 0
            private var applied: Int? = null
            private fun coordinate() = if (horizontal) view.left else view.top
            private fun move(delta: Int) {
                if (delta == 0) return
                if (horizontal) view.offsetLeftAndRight(delta) else view.offsetTopAndBottom(delta)
            }
            fun to(target: Int) {
                val current = coordinate()
                if (current != applied) before = current
                move(target-current)
                applied = target
            }
            fun reset() {
                if (coordinate() == applied) move(before-coordinate())
                applied = null
            }
        }
        private val vertical = Shift(content,false)
        private val hidden = mutableMapOf<View,Shift>()
        private val xy = IntArray(2)
        // Keep Samsung's live content and hit targets. Remove the navy backing
        // in the result layer only, without reading or copying reply text.
        private val ink by lazy { RuntimeShader(REPLY_INK) }
        private var effectApplied = false
        private var effectWidth = 0
        private var revealed = false
        private val notification = (area.parent as? View)?.part("flexible_notification")
        private var start = -1L
        fun height(dim: View): Float = BixbyMotion.answerHeight(dim.width,area.height)
        fun fits(dim: View): Boolean = dim.width > 0 && area.height>0 &&
            height(dim) <= 1.10f && area.height < dim.height*.55f &&
            !(notification?.let { it.isShown && it.alpha>.1f && it.height>0 } ?: false)
        fun applyFrame(dim: View, answering: Boolean): Boolean {
            if (content.parent !== dim || area.parent !== content || dim.width <= 0) return false
            if (notification?.let { it.isShown && it.alpha > .1f && it.height > 0 } == true) return false
            if (answering && (!area.isHardwareAccelerated || !fits(dim) || !area.isShown || area.width <= 0)) return false
            val iterator = hidden.entries.iterator()
            while (iterator.hasNext()) {
                val (child,shift) = iterator.next()
                if (child.parent !== content || (child === area && answering)) {
                    shift.reset()
                    iterator.remove()
                }
            }
            // Keep the result laid out while waiting. Offscreen controls
            // cannot intercept taps like alpha-zero buttons would.
            for (i in 0 until content.childCount) {
                val child = content.getChildAt(i)
                if (child === area && answering) continue
                hidden.getOrPut(child) { Shift(child,true) }.to(-2*dim.width-child.width)
            }
            if (!answering) {
                vertical.reset()
                clearReplyEffect()
                start = -1L
                return true
            }
            dim.getLocationOnScreen(xy)
            val origin = xy[1]
            val inset = dim.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or
                WindowInsets.Type.displayCutout())?.top ?: 0
            val top = max(origin+(.111f*dim.width).roundToInt(),inset+2)
            if (top-origin+area.height > height(dim)*dim.width) return false
            area.getLocationOnScreen(xy)
            vertical.to(content.top + top - xy[1])
            revealAnswer(dim)
            return true
        }
        private fun revealAnswer(dim: View) {
            if (revealed && effectWidth == area.width) return
            val now = SystemClock.uptimeMillis()
            if (start < 0L) start = now
            val opacity = if (ValueAnimator.areAnimatorsEnabled())
                BixbyMotion.replyOpacity(now-start) else 1f
            ink.setFloatUniform("panelWidth",area.width.toFloat())
            ink.setFloatUniform("reveal",opacity)
            val effect = RenderEffect.createRuntimeShaderEffect(ink,"resultLayer")
            val r = dim.width*.006f*(1f-opacity)
            area.setRenderEffect(if (opacity > 0f && r > .5f)
                RenderEffect.createBlurEffect(r,r,effect,Shader.TileMode.CLAMP) else effect)
            effectApplied = true
            effectWidth = area.width
            revealed = opacity >= 1f
            if (!revealed) area.postInvalidateOnAnimation()
        }
        private fun clearReplyEffect() {
            if (effectApplied) area.setRenderEffect(null)
            effectApplied = false
            revealed = false
        }
        fun restore() {
            clearReplyEffect()
            start = -1L
            vertical.reset()
            hidden.values.forEach { it.reset() }
            hidden.clear()
        }
    }
}
