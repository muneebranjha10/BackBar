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
uniform float panelHeight;
uniform float2 lines;
uniform float textScale;
uniform float shortSide;
half4 main(float2 p) {
    if (reveal <= 0.0) return half4(0.0);
    bool compact = lines.y > lines.x;
    float metric = min(panelWidth,shortSide);
    float2 at = p;
    // Slide the live tile up behind the text, ending exactly at its native bounds.
    if (!compact) at.y -= metric*.033*(1.-reveal)*smoothstep(.15,.55,p.y/panelHeight);
    if (compact) {
        float2 pivot = float2(panelWidth*.5,lines.x);
        at = pivot + (p-pivot-float2(0.,metric*.014*(1.-reveal))) / textScale;
        if (at.y < lines.x-metric*.018 || at.y > lines.y+metric*.018) return half4(0.);
    }
    // Exclude the stock outline, rounded gutters and top drag tab.
    if (at.x < metric*.018 || at.x > panelWidth-metric*.018 ||
        at.y < metric*.040 || at.y > panelHeight-metric*.012) return half4(0.);
    half4 s = resultLayer.eval(at);
    if (s.a < .001) return half4(0.);
    float3 c = float3(s.rgb) / float(s.a);
    // Suppress the pale blue loading plate during reveal. Retain colour
    // on native actions once the full result is presented.
    float plate = smoothstep(.12,.28,c.b-c.r)*smoothstep(.32,.62,c.g);
    if (compact) {
        // Keep native shaping, line breaks and streaming updates, with white ink.
        float coverage = clamp((min(c.r,c.g)-.08)/.84,0.,1.);
        // Reveal from the first line down without extracting or reflowing the text.
        float row = smoothstep(lines.x,lines.y,at.y);
        float inkProgress = smoothstep(.36*row,.72+.28*row,reveal);
        return half4(half(coverage*inkProgress*(1.-plate))*s.a);
    }
    float navy = smoothstep(.045,.15,c.b-max(c.r,c.g))
        * (1.0-smoothstep(.43,.64,c.b));
    float paper = (1.0-smoothstep(.095,.29,max(c.r,c.g))) * navy;
    float trim = smoothstep(.12,.34,max(c.r,c.g));
    float fade = 1.-plate*(1.-smoothstep(.76,1.,reveal));
    // Let lower content emerge after the headline without moving its hit targets.
    float row = smoothstep(.17,.61,p.y/panelHeight);
    float progress = smoothstep(.42*row,.77+.23*row,reveal);
    return s * half(progress * (1.0-paper) * trim * fade);
}
"""
    private const val WINDOW = "com.samsung.android.bixby.agent.mainui.main.flexible.view.FlexibleWindow"
    private var active: Session? = null
    private var pending = WeakReference<ViewGroup>(null)
    private var warned = false
    @Volatile private var listener: SpeechLight? = null

    // In 4.1.30.2 the compact UI receives RmsData through cw.n.l(float).
    // Only observe that scalar after Samsung has delivered it to its UI.
    private fun installMeter() {
        val type = HookEnv.findClass("is.b") ?: return
        if (type.interfaces.none { it.name == "cw.n" } ||
            type.declaredFields.none { it.type.name == "is.c" }) return
        val callback = type.declaredMethods.singleOrNull { it.name == "l" &&
            it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(java.lang.Float.TYPE))
        } ?: return
        callback.intercept { chain ->
            val result = chain.proceed()
            val meter = listener
            if (meter != null) (chain.args.firstOrNull() as? Float)?.let {
                meter.offer(it,SystemClock.uptimeMillis())
            }
            result
        }
    }

    fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.BIXBY_GLASS,false)

    fun install() {
        val window = HookEnv.findClass(WINDOW) ?: return HookEnv.log("Bixby compact window unavailable")
        val modelType = window.findMethod("getViewModel") { it.parameterCount == 0 }?.returnType
        val readState = modelType?.findMethod("j") {
            it.parameterCount == 0 && it.returnType.name == "ks.h" && it.returnType.isEnum
        } ?: modelType?.declaredMethods?.filter { method ->
            method.parameterCount == 0 && !java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                method.returnType.isEnum && !method.isSynthetic &&
                CompactAssistantState.supports(method.returnType.declaredFields
                    .filter { it.isEnumConstant }.map { it.name }.toSet())
        }?.singleOrNull()?.apply { isAccessible = true }
            ?: return HookEnv.log("Bixby version has different compact UI states")
        runCatching { installMeter() }.onFailure { HookEnv.log("Speech light unavailable",it) }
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
                active?.stop()
            }
        }
        HookEnv.log("Bixby compact glass hooks installed")
    }

    private fun dismiss(host: ViewGroup, detached: Boolean) {
        if (pending.get() === host) pending.clear()
        if (active?.window === host) active?.stop(animate = !detached, detached = detached)
    }
    private fun request(window: ViewGroup, readState: Method) {
        if (active?.window === window) {
            if (active?.closing == true) active?.stop() else return
        }
        if (pending.get() === window) return
        val token = WeakReference(window)
        pending = token
        val startup = object : Runnable {
            private val start = SystemClock.uptimeMillis()
            private fun later() {
                if (GlassTiming.retryStartup(SystemClock.uptimeMillis()-start)) {
                    window.postOnAnimationDelayed(this,if (SystemClock.uptimeMillis()-start < 160L) 0L else 48L)
                } else {
                    token.clear()
                    if (enabled()) HookEnv.log("Compact glass timed out waiting for the Bixby layout")
                }
            }
            override fun run() {
                if (pending !== token || token.get() !== window) return
                if (!window.isAttachedToWindow) { token.clear(); return }
                runCatching {
                    if (!enabled() || window.windowVisibility != View.VISIBLE) return later()
                    // On first launch the display can still be waking up.
                    // Retry before touching any native views, never over keyguard.
                    if (window.context.getSystemService(PowerManager::class.java)?.isInteractive != true ||
                        window.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false)
                        return later()
                    val model = window.call("getViewModel") ?: return later()
                    val dim = window.part("flexible_dim_background") as? FrameLayout ?: return later()
                    if (!dim.isShown || dim.width <= 0 || dim.height <= 0) return later()
                    val area = dim.part("flexible_result_area") ?: return later()
                    val content = dim.part("flexible_content_area") as? ViewGroup ?: return later()
                    if (area.parent !== content || content.parent !== dim ||
                        readState.invoke(model) !is Enum<*>) return later()
                    token.clear()
                    active?.stop()
                    val session = Session(window,dim,content,area,model,readState)
                    active = session
                    session.run()
                }.onFailure { token.clear(); report(it) }
            }
        }
        // A post alone can run after the first draw. Try the measured tree
        // before it is submitted, allowing one new layout for the added views.
        val observer = window.viewTreeObserver
        observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val tree = if (observer.isAlive) observer else window.viewTreeObserver
                if (tree.isAlive) tree.removeOnPreDrawListener(this)
                if (pending !== token || token.get() !== window) return true
                window.removeCallbacks(startup)
                startup.run()
                return active?.window !== window
            }
        })
        window.post(startup)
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
        private var firstFrame = -1L
        private var lastLease = -1L
        private var lastStage = Stage.CLOSED
        private var lastHeight = 0f
        private var lastWidth = 0f
        private var lastUnit = 0
        private var lastAnchor = -1
        private var lastCenter = -1
        private var lastTop = -1
        private val placement = Placement(content,area,surface.economical)
        private val expand = View(window.context).apply {
            visibility = View.INVISIBLE
            contentDescription = "Show Bixby actions"
            setOnClickListener {
                placement.probe.expanded = true
                schedule(0L)
            }
        }
        private val anchor = IntArray(2)
        private var attached = false
        var closing = false
            private set
        private var answering = false
        private var holding = false
        private val reveal = Runnable { stop() }

        override fun run() {
            if (active !== this || closing) return
            runCatching {
                val now = SystemClock.uptimeMillis()
                if (!window.isAttachedToWindow || power?.isInteractive != true ||
                    keyguard?.isKeyguardLocked != false || window.display?.displayId != 0 ||
                    !enabled()) return stop()
                if (!dim.isShown || dim.width == 0 || window.windowVisibility != View.VISIBLE) {
                    if (!attached && GlassTiming.retryStartup(now-started)) return schedule(32L)
                    return stop()
                }
                if (dim.height < 1 || dim.width < min(window.rootView.width,window.rootView.height)*.90f ||
                    window.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
                    if (!attached && GlassTiming.retryStartup(now-started)) return schedule(32L)
                    return stop()
                }
                val unit = BixbyMotion.unit(dim.width,dim.height)
                if (!attached) {
                    surface.failure = { stop() }
                    dim.addView(surface,0,FrameLayout.LayoutParams(-1,-1))
                    attached = true
                    dim.addView(expand,FrameLayout.LayoutParams((unit*.32f).roundToInt(),
                        (unit*.105f).roundToInt()))
                    dim.viewTreeObserver.addOnPreDrawListener(this)
                }
                val state = (readState.invoke(model) as? Enum<*>)?.name ?: return stop()
                val phase = model.field("D0")?.javaClass?.simpleName.orEmpty()
                val result = area.isShown && area.alpha > .04f && area.width>0 && area.height>0
                // Silence isn't a dismissal. Only the window owns that lifecycle.
                val stage = route.update(state,phase,result,now)
                // Silence and recognition gaps must not create fabricated peaks.
                val listen = stage == Stage.LISTENING && (state == "LISTENING" || state == "STREAMING")
                if (listen && listener == null) listener = SpeechLight()
                if (!listen) listener = null
                surface.speech = listener
                answering = stage == Stage.ANSWER
                holding = answering && !result
                if (holding) {
                    expand.visibility = View.INVISIBLE
                    if (!placement.applyFrame(dim,false,preserveReveal = true)) return stop()
                    return schedule(32L)
                }
                if (route.timedOut(now)) return stop()
                if (answering) placement.measure(now,phase == "Streaming")
                else placement.probe.reset()
                if (!placement.applyFrame(dim,answering)) return stop()
                surface.visibility = View.VISIBLE
                val height = if (answering) placement.height(dim) else .52f
                val width = if (answering) BixbyMotion.panelWidth(dim.width,dim.height,area.width) else .94f
                surface.answerTop = placement.cardTop
                if (firstFrame < 0L) firstFrame = now
                surface.show(stage,height,now,width)
                if (answering && placement.probe.lines != null) {
                    val params = expand.layoutParams
                    val handleWidth = (unit*.32f).roundToInt()
                    if (params.width != handleWidth) {
                        params.width = handleWidth
                        params.height = (unit*.105f).roundToInt()
                        expand.layoutParams = params
                    }
                    expand.x = (dim.width-handleWidth)*.5f
                    expand.y = placement.cardTop + unit*(height-.105f)
                    expand.visibility = View.VISIBLE
                } else expand.visibility = View.INVISIBLE
                val top = placement.cardTop.roundToInt()
                dim.getLocationOnScreen(anchor)
                // Insets can offset a landscape window on just one side.
                // Send actual bounds so the launcher bends the same pixels.
                val centerX = anchor[0]+dim.width/2
                if (stage != lastStage || now-lastLease >= GlassTiming.leaseInterval(now-firstFrame) || lastHeight != height ||
                    lastWidth != width || lastTop != top || lastUnit != unit || lastAnchor != anchor[1] ||
                    lastCenter != centerX) {
                    HomeLens.send(window.context,stage,now,anchor[1].coerceIn(0,unit/4),height,top,width,
                        centerX=centerX,unit=unit,openedAt=firstFrame)
                    lastCenter = centerX
                    lastLease = now
                    lastStage = stage
                    lastHeight = height
                    lastWidth = width
                    lastTop = top
                    lastUnit = unit
                    lastAnchor = anchor[1]
                }
                schedule(if (answering) 85L else 40L)
            }.onFailure { report(it); stop() }
        }
        private fun schedule(ms: Long) {
            window.removeCallbacks(this)
            window.postDelayed(this,ms)
        }
        override fun onPreDraw(): Boolean {
            if (active === this && closing) {
                // A native layout pass can reset offsets during the closing animation.
                runCatching { placement.applyFrame(dim,false) }.onFailure { report(it) }
            } else if (active === this) {
                // A streaming layout can disappear briefly during a relayout.
                // Keep it offscreen until the next state sample, never flash stock UI.
                val visible = answering && !holding && area.isShown && area.alpha > .04f &&
                    area.width > 0 && area.height > 0
                if (answering && !holding && !visible) {
                    expand.visibility = View.INVISIBLE
                    schedule(0L)
                }
                val ok = runCatching { placement.applyFrame(dim,visible,preserveReveal = answering) }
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
        private fun releaseLens(detached: Boolean = false,cancel: Boolean = false) {
            if (lastLease < 0L) return
            lastStage = Stage.CLOSED
            HomeLens.send(window.context,Stage.CLOSED,SystemClock.uptimeMillis(),anchor[1],
                detached=detached,cancel=cancel)
            if (detached || cancel) lastLease = -1L
        }
        fun stop(animate: Boolean = false, detached: Boolean = false) {
            if (active !== this) return
            window.removeCallbacks(this)
            listener = null
            surface.speech = null
            answering = false
            val canAnimate = surface.visibility == View.VISIBLE && attached &&
                ValueAnimator.areAnimatorsEnabled() && power?.isInteractive == true &&
                keyguard?.isKeyguardLocked == false && enabled()
            if (animate && canAnimate && dim.isAttachedToWindow) {
                if (closing) return
                runCatching { placement.applyFrame(dim,false) }
                expand.visibility = View.INVISIBLE
                closing = true
                surface.show(Stage.CLOSED)
                releaseLens()
                window.postDelayed(reveal,BixbyMotion.MAX_CLOSE+32L)
                return
            }
            releaseLens(detached=detached && canAnimate,cancel=!detached || !canAnimate)
            runCatching { placement.restore() }
            active = null
            surface.failure = null
            window.removeCallbacks(reveal)
            runCatching {
                if (dim.viewTreeObserver.isAlive) dim.viewTreeObserver.removeOnPreDrawListener(this)
                if (expand.parent === dim) dim.removeView(expand)
                if (surface.parent === dim) dim.removeView(surface)
            }
        }
    }

    /** Keep the native card and its real hit targets together. Never reparent the WebView. */
    private class Placement(val content: ViewGroup, val area: View, val economical: Boolean) {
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
        // In FlexibleWindow 4.1.30.2 these are separate siblings of the
        // renderer. Move only the decorative backing, leaving all actions live.
        private val backing = if (area.part("flexible_renderer_view") != null)
            listOf("flexible_blur_background","flexible_blur_dim_background")
                .mapNotNull { area.part(it) }
                .filter { it.parent === area && !it.isClickable && !it.isFocusable }
                .map { Shift(it,true) }
            else emptyList()
        private val vertical = Shift(content,false)
        private val horizontal = Shift(content,true)
        private val hidden = mutableMapOf<View,Shift>()
        private val xy = IntArray(2)
        // Keep Samsung's live content and hit targets. Remove the navy backing
        // in the result layer only, without reading or copying reply text.
        private val ink by lazy { RuntimeShader(REPLY_INK) }
        private var effectApplied = false
        private var effectWidth = 0
        private var effectHeight = 0
        private var effectUnit = 0
        private var effectLines: ReplyProbe.Lines? = null
        private var lastOpacity = -1f
        private val notification = (area.parent as? View)?.part("flexible_notification")
        private var start = -1L
        val probe = ReplyProbe(area)
        fun measure(now: Long, streaming: Boolean) {
            // Let a clipped native renderer paint at its real horizontal
            // position before choosing the first target height.
            hidden.remove(area)?.reset()
            backing.forEach { it.to(-2*area.width) }
            probe.measure(now,streaming)
        }
        var cardTop = 0f
            private set

        // End the parent hit region above the hidden toolbar. A clip shader
        // alone would leave invisible buttons active behind the glass.
        private var normalHeight = 0
        private var clippedHeight = -1
        private fun trimParent(bottom: Int?) {
            if (content.height != clippedHeight) normalHeight = content.height
            val height = if (bottom == null) normalHeight
                else (bottom-content.top).coerceIn(0,normalHeight.coerceAtLeast(0))
            if (content.height != height) content.bottom = content.top + height
            clippedHeight = if (bottom == null) -1 else height
        }

        fun height(dim: View): Float {
            val unit = BixbyMotion.unit(dim.width,dim.height)
            val lines = probe.lines ?: return BixbyMotion.answerHeight(unit,area.height)
            return BixbyMotion.compactHeight(unit,lines.end-lines.first)
        }
        private fun fits(dim: View): Boolean {
            val unit = BixbyMotion.unit(dim.width,dim.height)
            val insets = dim.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or
                WindowInsets.Type.displayCutout())
            dim.getLocationOnScreen(xy)
            val top = max(.028f*unit,(insets?.top ?: 0)-xy[1]+.009f*unit)
            val bottom = dim.height-(insets?.bottom ?: 0)
            val h = height(dim)
            return area.height > 0 && area.width <= dim.width && h <= 1.10f &&
                top+h*unit <= bottom && (dim.width >= dim.height || area.height < dim.height*.55f)
        }
        fun applyFrame(dim: View, answering: Boolean, preserveReveal: Boolean = false): Boolean {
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
                backing.forEach { it.reset() }
                trimParent(null)
                vertical.reset()
                horizontal.reset()
                clearReplyEffect()
                if (!preserveReveal) start = -1L
                return true
            }
            dim.getLocationOnScreen(xy)
            backing.forEach { it.to(-2*area.width) }
            val origin = xy[1]
            val center = xy[0]+dim.width/2
            val unit = BixbyMotion.unit(dim.width,dim.height)
            val inset = dim.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or
                WindowInsets.Type.displayCutout())?.top ?: 0
            cardTop = max(unit*.028f,inset-origin+unit*.009f)
            val lines = probe.lines
            val textOffset = if (lines == null) unit*.040f
                else unit*BixbyMotion.TEXT_TOP - lines.first
            val top = origin + (cardTop+textOffset).roundToInt()
            area.getLocationOnScreen(xy)
            horizontal.to(content.left + center - (xy[0]+area.width/2))
            vertical.to(content.top + top - xy[1])
            trimParent(lines?.let {
                top-origin + (it.first + (it.end-it.first)*BixbyMotion.TEXT_SCALE + .030f*unit).roundToInt()
            })
            revealAnswer(dim,lines)
            return true
        }
        private fun revealAnswer(dim: View, lines: ReplyProbe.Lines?) {
            val unit = BixbyMotion.unit(dim.width,dim.height)
            val now = SystemClock.uptimeMillis()
            if (start < 0L) start = now
            val opacity = if (ValueAnimator.areAnimatorsEnabled())
                BixbyMotion.replyOpacity(now-start) else 1f
            // Reuse the transparent effect during the initial delay and
            // avoid rebuilding identical effects twice in one frame.
            if (lastOpacity == opacity && effectWidth == area.width && effectHeight == area.height &&
                effectLines == lines && effectUnit == unit) {
                if (opacity < 1f) area.postInvalidateOnAnimation()
                return
            }
            ink.setFloatUniform("panelWidth",area.width.toFloat())
            ink.setFloatUniform("panelHeight",area.height.toFloat())
            ink.setFloatUniform("shortSide",unit.toFloat())
            ink.setFloatUniform("lines",lines?.first ?: 0f,lines?.end ?: 0f)
            ink.setFloatUniform("textScale",BixbyMotion.TEXT_SCALE)
            ink.setFloatUniform("reveal",opacity)
            val effect = RenderEffect.createRuntimeShaderEffect(ink,"resultLayer")
            val r = unit*.011f*(1f-opacity)
            area.setRenderEffect(if (!economical && opacity > 0f && r > .5f)
                RenderEffect.createBlurEffect(r,r,effect,Shader.TileMode.CLAMP) else effect)
            effectApplied = true
            effectWidth = area.width
            effectHeight = area.height
            effectUnit = unit
            effectLines = lines
            lastOpacity = opacity
            if (opacity < 1f) area.postInvalidateOnAnimation()
        }
        private fun clearReplyEffect() {
            if (effectApplied) area.setRenderEffect(null)
            effectApplied = false
            effectLines = null
            lastOpacity = -1f
        }
        fun restore() {
            trimParent(null)
            probe.reset()
            clearReplyEffect()
            start = -1L
            vertical.reset()
            horizontal.reset()
            hidden.values.forEach { it.reset() }
            hidden.clear()
            backing.forEach { it.reset() }
        }
    }
}
