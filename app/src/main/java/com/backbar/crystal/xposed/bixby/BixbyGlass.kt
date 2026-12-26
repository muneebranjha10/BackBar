package com.backbar.crystal.xposed.bixby

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Rect
import android.widget.ScrollView
import android.widget.EditText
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
    // Full-height text uses the same top-down ink timing as a compact answer.
    if (lines.y < 0.) {
        float row = smoothstep(metric*.04,min(panelHeight,metric),at.y);
        float progress = smoothstep(.36*row,.72+.28*row,reveal);
        // Preserve small blue action glyphs, suppress continuous loading plates.
        if (plate > .1) {
            half4 a = resultLayer.eval(float2(panelWidth*.15,at.y));
            half4 b = resultLayer.eval(float2(panelWidth*.85,at.y));
            float delta = max(length(float3(a.rgb-s.rgb)),length(float3(b.rgb-s.rgb)));
            fade *= smoothstep(.015,.09,delta);
        }
        return s * half(progress * (1.-paper) * trim * fade);
    }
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
        // Only inside the compact assistant process. Observe the existing
        // scalar listener callback, never request recognition or audio.
        for (owner in listOf("android.speech.SpeechRecognizerImpl", "android.speech.SpeechRecognizer")) {
            val type = HookEnv.findClass(owner + "\$InternalListener") ?: continue
            val method = type.declaredMethods.singleOrNull { it.name == "onRmsChanged" &&
                it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(java.lang.Float.TYPE))
            } ?: continue
            runCatching {
                method.intercept { chain ->
                    val result = chain.proceed()
                    (chain.args.firstOrNull() as? Float)?.let {
                        listener?.offerDb(it,SystemClock.uptimeMillis())
                    }
                    result
                }
            }
        }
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
        val window = HookEnv.findClass(WINDOW)
        if (window == null) {
            // Different Bixby builds may move the compact window to an Activity.
            // Match only the three known compact resource IDs, never a generic dialog.
            val count = android.app.Activity::class.java.hookAllAfter("onWindowFocusChanged") { chain,_ ->
                val activity = chain.thisObject as? android.app.Activity ?: return@hookAllAfter
                if (activity.packageName != ReportContract.BIXBY || chain.args.firstOrNull() != true ||
                    !enabled() || compact != null || active != null) return@hookAllAfter
                val decor = activity.window?.decorView ?: return@hookAllAfter
                decor.post {
                    runCatching {
                        val dim = decor.part("flexible_dim_background") as? ViewGroup ?: return@runCatching
                        val content = dim.part("flexible_content_area") as? ViewGroup ?: return@runCatching
                        if (content.part("flexible_result_area") != null && dim.isAttachedToWindow &&
                            dim.isShown && dim.hasWindowFocus() && enabled() && compact == null && active == null) {
                            HookEnv.log("Bixby compact activity lens")
                            showLens(dim)
                        }
                    }.onFailure(::report)
                }
            }
            HookEnv.log("Bixby compact class unavailable, activity fallback hooks=$count")
            return
        }
        val modelType = window.findMethod("getViewModel") { it.parameterCount == 0 }?.returnType
        val readState = modelType?.findMethod("j") {
            it.parameterCount == 0 && it.returnType.name == "ks.h" && it.returnType.isEnum
        } ?: modelType?.declaredMethods?.filter { method ->
            method.parameterCount == 0 && !java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                method.returnType.isEnum && !method.isSynthetic &&
                CompactAssistantState.supports(method.returnType.declaredFields
                    .filter { it.isEnumConstant }.map { it.name }.toSet())
        }?.singleOrNull()?.apply { isAccessible = true }
        // Some versions inherit the window callbacks. Listen on the exact
        // compact host, without installing hooks on shared framework classes.
        val lifecycle = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (v is ViewGroup) runCatching { request(v,readState) }.onFailure(::report)
            }
            override fun onViewDetachedFromWindow(v: View) {
                if (v is ViewGroup) runCatching { dismiss(v,true) }.onFailure(::report)
            }
        }
        window.declaredConstructors.forEach { ctor ->
            ctor.intercept { chain ->
                val value = chain.proceed()
                runCatching {
                    (chain.thisObject as? ViewGroup)?.let {
                        it.removeOnAttachStateChangeListener(lifecycle)
                        it.addOnAttachStateChangeListener(lifecycle)
                    }
                }.onFailure(::report)
                value
            }
        }
        window.hookAllAfter("onPrepare") { c,_ ->
            (c.thisObject as? ViewGroup)?.let { request(it,readState) }
        }
        window.hookAllBefore("onDismiss") { c ->
            (c.thisObject as? ViewGroup)?.let { dismiss(it,false) }
        }
        runCatching { installMeter() }.onFailure { HookEnv.log("Speech light unavailable",it) }
        window.hookAllAfter("onAttachedToWindow") { c,_ ->
            (c.thisObject as? ViewGroup)?.let { request(it,readState) }
        }
        // The window can stay attached across consecutive side-key requests.
        window.hookAllAfter("onWindowFocusChanged") { c,_ ->
            val host = c.thisObject as? ViewGroup ?: return@hookAllAfter
            if (c.args.firstOrNull() == true && host.isAttachedToWindow && enabled() &&
                host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true) {
                runCatching { request(host,readState) }.onFailure(::report)
            }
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
                compact?.stop()
            }
        }
        HookEnv.log("Bixby compact glass hooks installed")
    }

    // Unknown compact layouts keep all Samsung controls. Only draw a
    // non-interactive lens while that exact window owns the foreground.
    private var compact: LensOnly? = null
    private fun showLens(host: ViewGroup) {
        if (active != null || !enabled() || !host.isAttachedToWindow) return
        compact?.stop()
        val lens = LensOnly(host)
        compact = lens
        lens.run()
    }
    private class LensOnly(val host: ViewGroup) : Runnable {
        private val surface = BixbySurface(host.context)
        private val start = SystemClock.uptimeMillis()
        private var lease = -1L
        private val xy = IntArray(2)
        fun stop() {
            if (compact !== this) return
            compact = null
            host.removeCallbacks(this)
            surface.failure = null
            host.overlay.remove(surface)
            if (lease >= 0) HomeLens.send(host.context,Stage.CLOSED,SystemClock.uptimeMillis(),cancel=true)
        }
        override fun run() {
            if (compact !== this) return
            runCatching {
                val ctx = host.context
                val now = SystemClock.uptimeMillis()
                if (!enabled() || !host.isAttachedToWindow || !host.isShown ||
                    host.windowVisibility != View.VISIBLE || host.display?.displayId != 0 ||
                    !host.isHardwareAccelerated || host.width <= 0 || host.height <= 0 ||
                    host.height < min(host.rootView.width,host.rootView.height)*.75f ||
                    ctx.getSystemService(PowerManager::class.java)?.isInteractive != true ||
                    ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
                    host.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true ||
                    !host.hasWindowFocus()) return stop()
                if (lease < 0L) {
                    surface.failure = { host.post { stop() } }
                    host.overlay.add(surface)
                    surface.show(Stage.LISTENING,now=now)
                }
                if (surface.width != host.width || surface.height != host.height) {
                    surface.measure(View.MeasureSpec.makeMeasureSpec(host.width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(host.height,View.MeasureSpec.EXACTLY))
                    surface.layout(0,0,host.width,host.height)
                }
                if (lease < 0L || now-lease >= 900L) {
                    host.getLocationOnScreen(xy)
                    HomeLens.send(ctx,Stage.LISTENING,now,xy[1],centerX=xy[0]+host.width/2,
                        unit=BixbyMotion.unit(host.width,host.height),openedAt=start)
                    lease = now
                }
                host.postDelayed(this,120L)
            }.onFailure { stop(); report(it) }
        }
    }
    private fun dismiss(host: ViewGroup, detached: Boolean) {
        if (compact?.host === host) compact?.stop()
        if (pending.get() === host) pending.clear()
        if (active?.window === host) active?.stop(animate = !detached, detached = detached)
    }
    private fun request(window: ViewGroup, readState: Method?) {
        if (compact?.host === window) return
        if (active?.window === window) {
            if (active?.closing == true) active?.stop() else return
        }
        if (pending.get() === window) return
        val token = WeakReference(window)
        pending = token
        val startup = object : Runnable {
            private val start = SystemClock.uptimeMillis()
            private fun later() {
                if (GlassTiming.retryStartup(SystemClock.uptimeMillis()-start) && (readState != null || SystemClock.uptimeMillis()-start < 260L)) {
                    window.postOnAnimationDelayed(this,if (SystemClock.uptimeMillis()-start < 160L) 0L else 48L)
                } else {
                    token.clear()
                    if (enabled() && active == null) runCatching {
                        HookEnv.log("Bixby compact layout changed, using foreground lens")
                        showLens(window)
                    }.onFailure(::report)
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
                    val reader = readState ?: model.javaClass.declaredMethods.singleOrNull { method ->
                        method.parameterCount == 0 && !java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                            method.returnType.isEnum && !method.isSynthetic &&
                            CompactAssistantState.supports(method.returnType.declaredFields
                                .filter { it.isEnumConstant }.map { it.name }.toSet())
                    }?.apply { isAccessible = true } ?: return later()
                    val dim = window.part("flexible_dim_background") as? FrameLayout ?: return later()
                    if (!dim.isShown || dim.width <= 0 || dim.height <= 0) return later()
                    val area = dim.part("flexible_result_area") ?: return later()
                    val content = dim.part("flexible_content_area") as? ViewGroup ?: return later()
                    if (area.parent !== content || content.parent !== dim ||
                        reader.invoke(model) !is Enum<*>) return later()
                    token.clear()
                    compact?.stop()
                    active?.stop()
                    val session = Session(window,dim,content,area,model,reader)
                    active = session
                    session.run()
                }.onFailure {
                    token.clear()
                    report(it)
                    if (active == null) runCatching { showLens(window) }.onFailure(::report)
                }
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
        private val scroll = ReplyScroll(area) { if (!surface.sheet.open) toggleSheet(true) }
        private val bar = FollowUpBar(window.context) { action -> followUp(action) }
        private val collapse = android.widget.TextView(window.context).apply {
            visibility = View.INVISIBLE
            gravity = Gravity.CENTER
            text = "⌄"
            textSize = 23f
            setTextColor(android.graphics.Color.WHITE)
            contentDescription = "Collapse reply"
            setOnClickListener { toggleSheet(false) }
        }
        private fun toggleSheet(open: Boolean) {
            if (!answering || closing || holding || surface.sheet.open == open) return
            placement.probe.expanded = true
            surface.sheet.set(open,SystemClock.uptimeMillis(),ValueAnimator.areAnimatorsEnabled())
            surface.invalidate()
            lastLease = -10000L
            schedule(0)
        }

        // Both entry points keep the launcher lens alive during keyboard startup.
        private fun followUp(action: Int) {
            if (active !== this || !answering || !surface.sheet.open) return
            if (action == 1) beginTyping() else nativeInput(action)
        }

        private fun nativeInput(action: Int) {
            stop()
            val names = when (action) {
                2 -> listOf("flexible_mic_button","mic_button","btn_mic","microphone_button")
                else -> return
            }
            window.post {
                if (!window.isAttachedToWindow || active != null || keyguard?.isKeyguardLocked != false) return@post
                runCatching {
                    names.firstNotNullOfOrNull { name ->
                        window.part(name)?.takeIf { it.isShown && it.isEnabled && it.isClickable }
                    }?.performClick()
                }
            }
        }
        private var typingUntil = 0L
        private var keyboardRequested = false
        private var keyboardSeen = false
        private val conversation = content.part("flexible_compose_conversation_area_container")
            ?.takeIf { it.parent === content && it.part("flexible_conversation_area") != null }
        private var composeInput = false
        private fun beginTyping() {
            if (closing || typingUntil != 0L || keyguard?.isKeyguardLocked != false) return
            val animate = ValueAnimator.areAnimatorsEnabled()
            val fold = surface.sheet.open && animate
            if (surface.sheet.open) toggleSheet(false)
            typingUntil = SystemClock.uptimeMillis() + (if (fold) 450L else 0L) +
                (if (animate) BixbyMotion.TYPE_MS else 0L)
            schedule(0)
        }

        private fun updateKeyboard(now: Long, ime: Boolean): Boolean {
            // Start the system keyboard during the last part of the expansion.
            if (now < typingUntil-134L) return true
            if (!keyboardRequested) {
                keyboardRequested = true
                val button = listOf("flexible_keyboard_button","keyboard_button","btn_keyboard","keyboard_icon")
                    .firstNotNullOfOrNull { name ->
                        window.part(name)?.takeIf { it.isShown && it.isEnabled && it.isClickable }
                    }
                if (button != null) {
                    if (!button.performClick() || active !== this || closing) return false
                } else {
                    // Samsung 4.1.30.2 has no keyboard View ID. The keyboard,
                    // voice and submit controls all belong to one Compose island.
                    val native = conversation ?: return false
                    if (!placement.bindConversation(native)) return false
                    composeInput = true
                    surface.nativeConversation = true
                    // Click only the keyboard action labelled by Samsung. If it is
                    // unavailable, the user can tap the real keyboard icon instead.
                    native.postOnAnimation {
                        if (active === this && !closing && keyguard?.isKeyguardLocked == false &&
                            window.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true) {
                            native.part("flexible_conversation_area")?.let { BixbyKeyboard.open(it) }
                        }
                    }
                }
            }
            if (keyboardSeen && !ime) return false
            keyboardSeen = keyboardSeen || ime
            if (composeInput) return conversation?.isShown == true
            if (now < typingUntil) return true
            val input = window.findFocus() as? EditText
            if (input == null || !input.isShown || input.width <= 0 || input.height <= 0)
                return !surface.editorVisible && now-typingUntil < 850L
            return placement.bindEditor(input)
        }
        private val orbTap = View(window.context).apply {
            visibility = View.INVISIBLE
            contentDescription = "Type to Bixby"
            setOnClickListener {
                if (active === this@Session && !closing && surface.editorVisible &&
                    keyguard?.isKeyguardLocked == false) {
                    nativeInput(2)
                } else if (active === this@Session && !closing && lastStage == Stage.LISTENING &&
                    typingUntil == 0L && keyguard?.isKeyguardLocked == false) {
                    beginTyping()
                }
            }
        }
        private var down = 0f
        private val placement = Placement(content,area,surface,scroll)
        private val expand = View(window.context).apply {
            visibility = View.INVISIBLE
            contentDescription = "Expand Bixby reply"
            setOnClickListener { toggleSheet(true) }
            setOnTouchListener { v,event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> down = event.rawY
                    MotionEvent.ACTION_MOVE -> if (abs(down-event.rawY) > bar.diameter*.42f) toggleSheet(true)
                    MotionEvent.ACTION_UP -> if (abs(event.rawY-down) < bar.diameter*.42f) v.performClick()
                }
                true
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
                val ime = window.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
                if (dim.height < 1 || dim.width < min(window.rootView.width,window.rootView.height)*.90f ||
                    (ime && typingUntil == 0L)) {
                    if (!attached && GlassTiming.retryStartup(now-started)) return schedule(32L)
                    return stop()
                }
                val unit = BixbyMotion.unit(dim.width,dim.height)
                if (!attached) {
                    surface.failure = { stop() }
                    dim.addView(surface,0,FrameLayout.LayoutParams(-1,-1))
                    attached = true
                    dim.addView(orbTap,FrameLayout.LayoutParams(1,1,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                    dim.addView(scroll,FrameLayout.LayoutParams(1,1))
                    dim.addView(expand,FrameLayout.LayoutParams((unit*.32f).roundToInt(),
                        (unit*.105f).roundToInt()))
                    dim.addView(bar,FrameLayout.LayoutParams(-1,bar.diameter,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                        .apply { leftMargin = 2*bar.gap; rightMargin = 2*bar.gap })
                    dim.addView(collapse,FrameLayout.LayoutParams(bar.diameter,bar.diameter,Gravity.TOP or Gravity.RIGHT))
                    dim.viewTreeObserver.addOnPreDrawListener(this)
                }
                val state = (readState.invoke(model) as? Enum<*>)?.name ?: return stop()
                val phase = model.field("D0")?.javaClass?.simpleName.orEmpty()
                val result = area.isShown && area.alpha > .04f && area.width>0 && area.height>0
                // Silence isn't a dismissal. Only the window owns that lifecycle.
                val routed = route.update(state,phase,result,now)
                // Never give up the glass lease just because a placeholder is slow.
                val typing = typingUntil != 0L
                if (typing && !updateKeyboard(now,ime)) {
                    // The IME also closes on submit. Restore the native strip and
                    // let the same session deliver the thinking/reply animation.
                    if (!keyboardSeen || ime) return stop()
                    placement.restore()
                    typingUntil = 0L
                    keyboardRequested = false
                    keyboardSeen = false
                    composeInput = false
                    return schedule(0)
                }
                val stage = if (typing && surface.sheet.progress(now) > 0f) Stage.ANSWER
                    else if (typing) Stage.TYPING
                    else if (route.timedOut(now) && result && routed == Stage.LISTENING &&
                    state != "LISTENING") Stage.ANSWER else routed
                // Silence and recognition gaps must not create fabricated peaks.
                val listen = stage == Stage.LISTENING && (state == "LISTENING" || state == "STREAMING")
                if (listen && listener == null) listener = SpeechLight()
                if (!listen) listener = null
                surface.speech = listener
                if (!composeInput && (stage.isOrb || surface.editorVisible)) {
                    val mic = surface.editorVisible
                    val lp = orbTap.layoutParams as FrameLayout.LayoutParams
                    val w = (unit*(if (mic) .115f else BixbyMotion.lens.w)).roundToInt()
                    if (lp.width != w) {
                        lp.width = w
                        lp.height = if (mic) w else (unit*BixbyMotion.lens.h).roundToInt()
                        orbTap.contentDescription = if (mic) "Speak to Bixby" else "Type to Bixby"
                        orbTap.layoutParams = lp
                    }
                    orbTap.translationX = if (mic) unit*(BixbyMotion.search.w*.5f-.112f) else 0f
                    dim.getLocationOnScreen(anchor)
                    orbTap.y = if (mic) max(0f,unit*BixbyMotion.search.top-anchor[1]) +
                        unit*BixbyMotion.search.h*.5f-w*.5f else unit*BixbyMotion.TOP
                    orbTap.visibility = View.VISIBLE
                } else orbTap.visibility = View.INVISIBLE
                answering = stage == Stage.ANSWER
                if (!answering) surface.sheet.set(false,now,false)
                val bottom = dim.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout())?.bottom ?: 0
                val barParams = bar.layoutParams as FrameLayout.LayoutParams
                if (barParams.bottomMargin != bottom+bar.gap) {
                    barParams.bottomMargin = bottom+bar.gap
                    bar.layoutParams = barParams
                }
                placement.reserve = bar.reserve
                holding = answering && !result
                if (holding) {
                    expand.visibility = View.INVISIBLE
                    if (!placement.applyFrame(dim,false,preserveReveal = true)) return stop()
                    return schedule(32L)
                }
                if (answering) placement.measure(now,phase == "Streaming")
                else placement.probe.reset()
                if (!placement.applyFrame(dim,answering)) return stop()
                surface.visibility = View.VISIBLE
                val height = if (answering) placement.height() else .52f
                val width = if (answering) BixbyMotion.panelWidth(dim.width,dim.height,area.width) else .94f
                surface.answerTop = placement.cardTop
                if (firstFrame < 0L) firstFrame = now
                surface.show(stage,height,now,width)
                if (answering && !surface.sheet.open) {
                    val params = expand.layoutParams
                    val handleWidth = (unit*.62f).roundToInt()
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
                        centerX=centerX,unit=unit,openedAt=firstFrame,
                        bar=if (surface.sheet.open) intArrayOf(anchor[1]+dim.height-bottom-bar.gap-bar.diameter/2,
                            dim.width-4*bar.gap,bar.diameter,bar.gap) else null)
                    lastCenter = centerX
                    lastLease = now
                    lastStage = stage
                    lastHeight = height
                    lastWidth = width
                    lastTop = top
                    lastUnit = unit
                    lastAnchor = anchor[1]
                }
                schedule(if (typing && !surface.editorVisible) 16L else if (answering) 85L else 40L)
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
                val p = if (visible) surface.sheet.progress(SystemClock.uptimeMillis()) else 0f
                bar.reveal(p)
                collapse.y = placement.cardTop
                collapse.visibility = if (p > .85f) View.VISIBLE else View.INVISIBLE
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
            orbTap.visibility = View.INVISIBLE
            bar.visibility = View.INVISIBLE
            collapse.visibility = View.INVISIBLE
            surface.sheet.set(false,SystemClock.uptimeMillis(),false)
            val canAnimate = !surface.editorVisible && surface.visibility == View.VISIBLE && attached &&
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
                if (orbTap.parent === dim) dim.removeView(orbTap)
                if (bar.parent === dim) dim.removeView(bar)
                if (collapse.parent === dim) dim.removeView(collapse)
                if (scroll.parent === dim) dim.removeView(scroll)
                if (expand.parent === dim) dim.removeView(expand)
                if (surface.parent === dim) dim.removeView(surface)
            }
        }
    }

    // A scrollable touch surface over the visible slice. The WebView stays
    // in its native hierarchy. ScrollView cancels the forwarded gesture on drag.
    private class ReplyScroll(private val result: View, private val onLift: () -> Unit) : ScrollView(result.context) {
        private val child = object : View(result.context) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    downY = event.y
                    native = false
                }
                // Dispatch a local copy. A renderer may offset its event for nested scrolling.
                val copy = MotionEvent.obtain(event)
                try { result.dispatchTouchEvent(copy) } finally { copy.recycle() }
                return true
            }
        }
        private var downY = 0f
        private var native = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        init {
            visibility = INVISIBLE
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            contentDescription = "Scroll reply"
            addView(child,FrameLayout.LayoutParams(-1,1))
        }
        private fun canMove(view: View, direction: Int): Boolean {
            if (!view.isShown) return false
            if (view.canScrollVertically(direction)) return true
            if (view is ViewGroup) for (i in 0 until view.childCount)
                if (canMove(view.getChildAt(i),direction)) return true
            return false
        }
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) native = false
            if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
                val delta = downY - (ev.y + scrollY)
                if (delta > slop*2) onLift()
                if (!native && abs(delta) > slop) {
                    val dir = if (delta > 0) 1 else -1
                    if (!canScrollVertically(dir) && canMove(result,dir)) native = true
                }
                if (native) return false
            }
            return super.onInterceptTouchEvent(ev)
        }
        fun hideReply() {
            if (visibility != INVISIBLE) {
                visibility = INVISIBLE
                fling(0)
                scrollTo(0,0)
            }
        }
        fun bind(left: Int, top: Int, extent: Int): Int {
            if (extent >= result.height) { hideReply(); return 0 }
            val lp = layoutParams
            if (lp.width != result.width || lp.height != extent) {
                lp.width = result.width
                lp.height = extent
                layoutParams = lp
            }
            if (child.layoutParams.height != result.height)
                child.layoutParams = FrameLayout.LayoutParams(-1,result.height)
            if (x != left.toFloat()) x = left.toFloat()
            if (y != top.toFloat()) y = top.toFloat()
            visibility = VISIBLE
            return ReplyViewport.offset(scrollY,result.height,extent)
        }
    }

    /** Keep the native card and its real hit targets together. Never reparent the WebView. */
    private class Placement(val content: ViewGroup, val area: View,
                            val surface: BixbySurface, val scroll: ReplyScroll) {
        private val economical = surface.economical
        private var previousClip: Rect? = null
        private val slice = Rect()
        private var clipping = false
        private var longReply = false
        private var lastLong = false
        private fun resetSlice() {
            scroll.hideReply()
            if (clipping && content.clipBounds == slice) content.clipBounds = previousClip
            clipping = false
        }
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

        // Keep the focused Samsung editor, its input connection and submit action.
        // Never read the query. Unknown hierarchies fall back to the stock window.
        private var editor: EditText? = null
        private var branch: View? = null
        private var undoEditor: (() -> Unit)? = null
        private var conversation: View? = null
        fun bindConversation(view: View): Boolean {
            if (view.parent !== content || !view.isShown || view.width <= 0 ||
                view.height <= 0 || !view.isEnabled) return false
            resetSlice()
            trimParent(null)
            vertical.reset()
            horizontal.reset()
            hidden.remove(view)?.reset()
            branch = view
            conversation = view
            surface.editorVisible = true
            return true
        }

        private fun placeConversation(dim: View, view: View): Boolean {
            if (view.parent !== content || !view.isShown || !view.isAttachedToWindow) return false
            val unit = BixbyMotion.unit(dim.width,dim.height)
            val shape = BixbyMotion.search
            if (view.width !in (unit*.44f).toInt()..dim.width ||
                view.height !in 1..(unit*shape.h*1.25f).toInt()) return false
            dim.getLocationOnScreen(xy)
            val targetX = xy[0] + (dim.width-view.width)/2
            val targetY = max(xy[1],(unit*shape.top).roundToInt()) +
                (unit*shape.h-view.height).roundToInt()/2
            view.getLocationOnScreen(xy)
            // Move the existing container with its original hit targets, IME
            // connection and font scale. No proxy input or query extraction.
            horizontal.to(content.left+targetX-xy[0])
            vertical.to(content.top+targetY-xy[1])
            return true
        }
        fun bindEditor(input: EditText): Boolean {
            if (editor != null) return editor === input && input.isEnabled
            if (!input.isEnabled || !input.onCheckIsTextEditor() ||
                input.transformationMethod is android.text.method.PasswordTransformationMethod ||
                (input.inputType and android.text.InputType.TYPE_MASK_CLASS) != android.text.InputType.TYPE_CLASS_TEXT)
                return false
            var child: View = input
            while (child.parent !== content) child = child.parent as? View ?: return false
            if (child === area) return false
            // The toolbar may paint a second opaque pill behind the field.
            // Only clear plain decorative fills, leaving stateful controls intact.
            val fills = mutableListOf<Pair<View,android.graphics.drawable.Drawable>>()
            var parent = input.parent as? View
            while (parent != null && parent !== content) {
                val fill = parent.background
                if (fill is android.graphics.drawable.ColorDrawable && !fill.isStateful)
                    fills.add(parent to fill)
                parent = parent.parent as? View
            }
            val originalWidth = input.layoutParams.width
            val fieldWidth = (BixbyMotion.unit(surface.width,surface.height)*.65f).roundToInt()
            val fit = fieldWidth > 0 && input.width > fieldWidth
            val bg = input.background
            val colors = input.textColors
            val hints = input.hintTextColors
            undoEditor = {
                if (fit && input.layoutParams.width == fieldWidth)
                    input.layoutParams = input.layoutParams.apply { width = originalWidth }
                fills.forEach { (v,fill) -> if (v.background == null) v.background = fill }
                if (input.background == null) input.background = bg
                input.setTextColor(colors)
                input.setHintTextColor(hints)
            }
            editor = input
            branch = child
            fills.forEach { (v,_) -> v.background = null }
            if (fit) input.layoutParams = input.layoutParams.apply { width = fieldWidth }
            input.background = null
            input.setTextColor(android.graphics.Color.WHITE)
            input.setHintTextColor(0xcfffffff.toInt())
            return true
        }

        private fun placeEditor(dim: View, input: EditText): Boolean {
            if (!input.hasFocus() || !input.isShown || branch?.parent !== content) return false
            val w = BixbyMotion.unit(dim.width,dim.height)
            val shape = BixbyMotion.search
            // Let the real editor remeasure so horizontal scrolling and selection
            // use the available width instead of clipping the cursor at the mic.
            if (input.width > (w*.65f).roundToInt() && input.isLayoutRequested) return true
            if (input.width !in (w*.22f).toInt()..(w*.65f).roundToInt() ||
                input.height !in 1..(w*.21f).toInt()) return false
            dim.getLocationOnScreen(xy)
            val targetX = xy[0]+dim.width/2-((shape.w*.5f-.105f)*w).roundToInt()
            val targetY = max(xy[1],(w*shape.top).roundToInt())+(w*shape.h*.5f).roundToInt()
            input.getLocationOnScreen(xy)
            horizontal.to(content.left+targetX-xy[0])
            vertical.to(content.top+targetY-xy[1]-input.height/2)
            content.getLocationOnScreen(xy)
            val x = targetX-xy[0]
            val y = targetY-xy[1]-input.height/2
            if (x < 0 || y < 0 || x+input.width > content.width || y+input.height > content.height) return false
            if (!clipping) previousClip = content.clipBounds
            slice.set(x,y,x+input.width,y+input.height)
            if (content.clipBounds != slice) content.clipBounds = slice
            clipping = true
            surface.editorVisible = true
            return true
        }

        var reserve = 0
        private var cardHeight = .52f
        fun height() = cardHeight

        fun applyFrame(dim: View, answering: Boolean, preserveReveal: Boolean = false): Boolean {
            if (content.parent !== dim || area.parent !== content || dim.width <= 0) return false
            if (notification?.let { it.isShown && it.alpha > .1f && it.height > 0 } == true) return false
            if (answering && (!area.isHardwareAccelerated || area.height <= 0 || !area.isShown || area.width <= 0)) return false
            val iterator = hidden.entries.iterator()
            while (iterator.hasNext()) {
                val (child,shift) = iterator.next()
                if (child.parent !== content || child === branch || (child === area && answering)) {
                    shift.reset()
                    iterator.remove()
                }
            }
            // Keep the result laid out while waiting. Offscreen controls
            // cannot intercept taps like alpha-zero buttons would.
            for (i in 0 until content.childCount) {
                val child = content.getChildAt(i)
                if (child === branch || (child === area && answering)) continue
                hidden.getOrPut(child) { Shift(child,true) }.to(-2*dim.width-child.width)
            }
            conversation?.let { return placeConversation(dim,it) }
            editor?.let { return placeEditor(dim,it) }
            if (!answering) {
                resetSlice()
                if (!preserveReveal) longReply = false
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
            val bottomInset = dim.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or
                WindowInsets.Type.displayCutout())?.bottom ?: 0
            val limit = ReplyViewport.limit(unit,dim.height-bottomInset-ceil(cardTop).toInt())
            val compact = probe.lines?.let { BixbyMotion.compactHeight(unit,it.end-it.first) }
            val full = BixbyMotion.answerHeight(unit,area.height)
            if ((compact ?: full) > limit) {
                longReply = true
                probe.expanded = true
            }
            val lines = probe.lines
            cardHeight = (if (lines == null) full else compact ?: full).coerceAtMost(limit)
            val textOffset = if (lines == null) unit*.040f
                else unit*BixbyMotion.TEXT_TOP - lines.first
            val progress = surface.sheet.progress(SystemClock.uptimeMillis())
            val top = origin + (cardTop+textOffset+progress*reserve*.68f).roundToInt()
            area.getLocationOnScreen(xy)
            horizontal.to(content.left + center - (xy[0]+area.width/2))
            val compactExtent = ReplyViewport.extent(unit,cardHeight,area.height)
            val available = (dim.height-bottomInset-reserve-(top-origin)).coerceIn(1,area.height)
            val extent = ReplySheet.extent(compactExtent,available,progress)
            val offset = if (lines == null && extent < area.height) {
                scroll.bind(dim.width/2-area.width/2,top-origin,extent)
            } else {
                scroll.hideReply()
                0
            }
            vertical.to(content.top + top - xy[1] - offset)
            if (lines == null) {
                // Clip after the reply shader and blur. Follow the actual animated
                // shell while the answer grows, including streaming relayouts.
                val frame = surface.replyFrame(SystemClock.uptimeMillis())
                val visible = if (progress > 0f) extent else
                    min(extent,(((frame?.h ?: 0f)-.15f)*unit).toInt().coerceAtLeast(0))
                val half = min(area.width/2,(((frame?.w ?: 0f)*.5f-.025f)*unit).toInt().coerceAtLeast(0))
                val cx = area.left+area.width/2
                val y = area.top+offset
                val current = content.clipBounds
                if (!clipping || current != slice) previousClip = current
                slice.set(cx-half,y,cx+half,y+visible)
                if (current != slice) content.clipBounds = slice
                clipping = true
            } else resetSlice()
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
                effectLines == lines && effectUnit == unit && lastLong == longReply) {
                if (opacity < 1f) area.postInvalidateOnAnimation()
                return
            }
            ink.setFloatUniform("panelWidth",area.width.toFloat())
            ink.setFloatUniform("panelHeight",area.height.toFloat())
            ink.setFloatUniform("shortSide",unit.toFloat())
            ink.setFloatUniform("lines",lines?.first ?: 0f,lines?.end ?: if (longReply) -1f else 0f)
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
            lastLong = longReply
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
            surface.editorVisible = false
            surface.nativeConversation = false
            conversation = null
            editor = null
            branch = null
            resetSlice()
            undoEditor?.invoke()
            undoEditor = null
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
