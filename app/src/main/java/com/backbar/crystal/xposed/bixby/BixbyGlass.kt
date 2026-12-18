package com.backbar.crystal.xposed.bixby

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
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
                val content = dim.part("flexible_content_area") ?: return@post
                if (area.parent !== content || content.parent !== dim) return@post
                active?.stop()
                val session = Session(window,dim,area,model,readState)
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
        val window: ViewGroup, val dim: FrameLayout, val area: View,
        val model: Any, val readState: Method
    ) : Runnable, ViewTreeObserver.OnPreDrawListener {
        private val surface = BixbySurface(window.context)
        private val route = BixbyStages()
        private val power = window.context.getSystemService(PowerManager::class.java)
        private val keyguard = window.context.getSystemService(KeyguardManager::class.java)
        private val started = SystemClock.uptimeMillis()
        private var lastLease = -1L
        private val placement = Placement(area)
        private val anchor = IntArray(2)
        private var attached = false
        var closing = false
            private set
        private var answering = false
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
                if (answering && !placement.fits(dim)) return stop(true)
                if (!answering) placement.restore()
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
            if (answering && active === this && !closing) runCatching {
                if (placement.fits(dim)) placement.position(dim) else {
                    placement.restore()
                    window.post(reveal)
                }
            }.onFailure { window.post(reveal) }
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
            runCatching { placement.restore() }
            if (animate && !closing && attached && dim.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
                closing = true
                surface.show(Stage.CLOSED)
                window.postDelayed(reveal,185L)
                return
            }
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
    private class Placement(val area: View) {
        private val xy = IntArray(2)
        private val renderer = area.part("flexible_renderer_view")
        private val notification = (area.parent as? View)?.part("flexible_notification")
        private var original = 0
        private var moved: Int? = null
        private var start = -1L
        private var blur = false
        fun height(dim: View): Float = max(.52f,area.height.toFloat()/dim.width+.162f)
        fun fits(dim: View): Boolean = dim.width > 0 && area.height>0 &&
            height(dim) <= 1.10f && area.height < dim.height*.55f &&
            !(notification?.let { it.isShown && it.alpha>.1f && it.height>0 } ?: false)
        fun position(dim: View) {
            val parent = area.parent as? View ?: return
            if (area.top != moved) original = area.top
            parent.getLocationOnScreen(xy)
            val inset = dim.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars() or
                WindowInsets.Type.displayCutout())?.top ?: 0
            val top = max((.111f*dim.width).roundToInt(),inset+2)-xy[1]
            if (top < 0 || top+area.height>parent.height) return restore()
            if (area.top != top) area.offsetTopAndBottom(top-area.top)
            moved = top
            if (renderer == null || !ValueAnimator.areAnimatorsEnabled()) return clearBlur()
            val now = SystemClock.uptimeMillis()
            if (start < 0L) start = now
            val t = ((now-start)/245f).coerceIn(0f,1f)
            if (t >= .95f) return clearBlur()
            val r = max(.5f,dim.width*.017f*(1f-t)*(1f-t))
            renderer.setRenderEffect(RenderEffect.createBlurEffect(r,r,Shader.TileMode.CLAMP))
            blur = true
            area.postInvalidateOnAnimation()
        }
        private fun clearBlur() {
            if (blur) renderer?.setRenderEffect(null)
            blur = false
        }
        fun restore() {
            clearBlur()
            start = -1L
            if (area.top == moved) area.offsetTopAndBottom(original-area.top)
            moved = null
        }
    }
}
