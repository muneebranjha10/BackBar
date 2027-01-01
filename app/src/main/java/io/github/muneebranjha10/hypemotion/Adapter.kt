package io.github.muneebranjha10.hypemotion

import android.animation.ValueAnimator
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.Interpolator
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.WeakHashMap
import kotlin.math.*

internal const val HOME = "com.sec.android.app.launcher"
internal const val GROUP = "hype_motion"
internal const val TAG = "HypeMotion"
internal const val PREFIX = "com.honeyspace.transition.anim.floating."

/** Resolve the complete launcher contract once, before enabling any interception. */
internal class Adapter(private val loader: ClassLoader, private val enabled: () -> Boolean,
                       private val blur: () -> Boolean) {
    private fun type(s: String) = loader.loadClass(PREFIX+s)
    private fun Class<*>.field(name: String, kind: Class<*>): Field =
        getDeclaredField(name).also { check(it.type == kind); it.isAccessible = true }
    private val intF = Float::class.javaPrimitiveType!!
    private val bool = Boolean::class.javaPrimitiveType!!
    private val value = type("calculator.ValueBaseCalculator")
    private val base = type("calculator.BaseCalculator")
    private val rect = type("calculator.RectBaseCalculator")
    private val icon = type("calculator.IconValueCalculator")
    private val spring = type("calculator.SpringCalculator")
    private val data = type("entity.FloatingInputData")
    private val output = type("entity.FloatingOutputData")
    private val player = type("PlayerImpl")
    private val vi = value.field("input", data)
    private val si = rect.field("input", data)
    private val widget = spring.field("isWidget", bool)
    private val duration = value.field("positionDuration", Long::class.javaPrimitiveType!!)
    private val timing = value.field("positionInterpolator", Interpolator::class.java)
    private val size = base.field("screenSize", IntArray::class.java)
    private val result = base.field("output", output)
    private val start = data.field("startRect", RectF::class.java)
    private val end = data.field("endRect", RectF::class.java)
    private val forward = data.field("isForward",bool)
    private val unsupported = listOf("needTopWindowOnly","isTranslucent","isMultiTargets",
        "startFromLock","startFromExtraDisplay").map { data.field(it,bool) }
    private val startRotation = data.field("startRotation",intF)
    private val endRotation = data.field("endRotation",intF)
    private val originalAlpha = data.field("startWindowAlpha",intF)
    private val current = output.field("currentRectF", RectF::class.java)
    private val x = output.field("x",intF)
    private val y = output.field("y",intF)
    private val width = output.field("width",intF)
    private val height = output.field("height",intF)
    private val scale = output.field("scale",intF)
    private val radius = output.field("radius",intF)
    private val fg = output.field("fgAlpha",intF)
    private val fgScale = output.field("fgScaleOffset",intF)
    private val win = output.field("windowAlpha",intF)
    private val source = player.field("inputData",data)
    private val destination = player.field("outputData",output)
    private val container = player.field("containerView", type("view.ContainerView"))
    val prepare = icon.getDeclaredMethod("calculate")
    val crop = base.getDeclaredMethod("calculateCropRect",RectF::class.java)
    val apply = player.getDeclaredMethod("apply",intF)
    val reset = player.getDeclaredMethod("reset")

    // Weak keys are calculator instances, never the mutable Kotlin data classes.
    private val sessions = WeakHashMap<Any,Flight>()
    private val applying = object : LinkedHashMap<Int,Flight>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int,Flight>?) = this.size > 12
    }
    private val effects = HashMap<Int,RenderEffect>()
    private val affected = WeakHashMap<View,Int>()
    private val reported = mutableSetOf<String>()

    private class Flight(input: Any, out: Any, val open: Boolean, val spring: Boolean,
                         val sw: Float,val sh: Float,val ms: Long,val alpha: Float) {
        val inputRef = WeakReference(input)
        val outputRef = WeakReference(out)
        val motion = Motion()
        val frame = RectF()
        var startTime = -1L
        var position = 0f
        var lastTime = -1L
        var previousX = 0f
        var previousY = 0f
        var previousW = 0f
        var speed = 0f
        var ready = false
        var shiftX = 0f
        var shiftY = 0f
        var ratio = 1f
        val unit = sw / 944f
        val timeScale = ValueAnimator.getDurationScale().coerceAtLeast(.01f)
    }

    private fun begin(c: Any, isSpring: Boolean): Flight? {
        if (!enabled() || !ValueAnimator.areAnimatorsEnabled()) return null
        if (isSpring && widget.getBoolean(c)) return null
        val input = (if(isSpring) si else vi).get(c) ?: return null
        if (unsupported.any { it.getBoolean(input) } ||
            startRotation.getFloat(input) != 0f || endRotation.getFloat(input) != 0f) return null
        val out = result.get(c) ?: return null
        val screen = size.get(c) as IntArray
        if (screen.size < 2) return null
        val sw = screen[0].toFloat()
        val sh = screen[1].toFloat()
        val open = forward.getBoolean(input)
        if (open && isSpring) return null
        val tile = (if(open) start else end).get(input) as RectF
        val app = (if(open) end else start).get(input) as RectF
        if (!Motion.supported(sw,sh,tile.width(),tile.height(),app.width(),app.height()) ||
            tile.centerX() !in 0f..sw || tile.centerY() !in 0f..sh) return null
        val alpha = originalAlpha.getFloat(input)
        if (!open && alpha !in .85f..1.01f) return null
        val f = Flight(input,out,open,isSpring,sw,sh,if(open) 580L else 650L,alpha.coerceIn(0f,1f))
        if (!isSpring) {
            // Keep Samsung's progress for insets, blur and listeners. Only record linear time.
            val native = timing.get(c) as Interpolator
            timing.set(c,Interpolator { t -> f.position=t; native.getInterpolation(t) })
            duration.setLong(c,f.ms)
        }
        sessions[c]=f
        applying[System.identityHashCode(out)] = f
        val route=if(open) "open" else if(isSpring) "spring close" else "value close"
        if(reported.add(route)) Log.i(TAG,"V3 active: $route")
        return f
    }
    @Synchronized fun prepareValue(c: Any) { begin(c,false) }

    /** At this point the launcher has resolved tracking offsets but has not calculated
     * the crop, leash transform, icon background size or container scale yet. */
    @Synchronized fun beforeCrop(c: Any) {
        val sc = c.javaClass == spring
        if (!sc && c.javaClass != icon) return
        val f=sessions[c] ?: (if(sc) begin(c,true) else null) ?: return
        f.ready=false
        val input=f.inputRef.get() ?: return
        val out=f.outputRef.get() ?: return
        if (result.get(c) !== out || (if(sc) si else vi).get(c) !== input) return
        val a=start.get(input) as RectF
        val b=end.get(input) as RectF
        val native=current.get(out) as? RectF ?: return
        val now=AnimationUtils.currentAnimationTimeMillis()
        if (f.startTime<0) f.startTime=now
        val t=if(sc) (now-f.startTime)/1000f/f.timeScale else f.position.coerceIn(0f,1f)*f.ms/1000f
        val m=f.motion
        if (f.open) {
            m.open(t,a.centerX(),a.centerY(),a.width(),a.height(),b.centerX(),b.centerY(),b.width(),b.height(),f.unit)
        } else {
            // A running swipe supplies the real release bounds. Do not replay the finger drag.
            val length=(.35f+.075f*Motion.smooth(abs(b.centerY()-a.centerY())/(f.sh*.31f)))
            val dx=(a.centerX()-f.sw*.5f)
            val vx=if(abs(dx)>f.sw*.015f) (dx*3.1f).coerceIn(-f.sw*.24f,f.sw*.24f)
                else (f.sw*.5f-b.centerX())*.23f
            val vy=-min(f.sh*.281f,a.centerY()*.81f)
            if (sc && t > length*.66f && native.width() in b.width()*.6f..b.width()*1.5f) {
                val k=Motion.smooth((t/length-.66f)/.34f)
                f.shiftX=(native.centerX()-b.centerX())*k
                f.shiftY=(native.centerY()-b.centerY())*k
                f.ratio=1+(native.width()/b.width()-1)*k
            }
            val elapsed = if(!sc && t>length) length + (t-length)*(.32f/(f.ms/1000f-length)) else t
            m.close(elapsed,length,a.centerX(),a.centerY(),a.width(),a.height(),b.centerX()+f.shiftX,
                b.centerY()+f.shiftY,b.width()*f.ratio,b.height()*f.ratio,f.unit,vx,vy)
        }
        if(!m.valid(f.sw,f.sh)) return
        if(f.lastTime>=0 && now>f.lastTime) {
            f.speed=(hypot(m.x-f.previousX,m.y-f.previousY)+abs(m.w-f.previousW)*.5f)/(now-f.lastTime)
        }
        f.lastTime=now; f.previousX=m.x; f.previousY=m.y; f.previousW=m.w
        val r=f.frame
        r.set(m.x-m.w*.5f,m.y-m.h*.5f,m.x+m.w*.5f,m.y+m.h*.5f)
        // Do not write to the RectFSpringAnim-owned object or to the original target.
        current.set(out,r)
        x.setFloat(out,r.left); y.setFloat(out,r.top)
        width.setFloat(out,m.w); height.setFloat(out,m.h)
        f.ready=true
    }

    @Synchronized fun beforeApply(p: Any) {
        val out=destination.get(p) ?: return
        val f=applying[System.identityHashCode(out)] ?: return
        if(!f.ready || f.outputRef.get() !== out || f.inputRef.get() !== source.get(p) ||
            current.get(out) !== f.frame) return
        val m=f.motion
        val s=scale.getFloat(out)
        if(s !in .01f..3f) return
        // Honeyspace takes radius in unscaled surface coordinates. The native container
        // applies s / containerScale to the same radius when drawing the floating icon.
        radius.setFloat(out,min(m.radius,min(m.w,m.h)*.47f)/s)
        fg.setFloat(out,m.icon)
        fgScale.setFloat(out,1f)
        win.setFloat(out,m.window * if(f.open) 1f else f.alpha)
        if (Looper.myLooper()!=Looper.getMainLooper()) return
        val v=container.get(p) as? View ?: return
        val level=if(blur() && m.icon>.02f && m.icon<.999f && v.isHardwareAccelerated)
            (f.speed*.7f/s).coerceIn(0f,10f).roundToInt() else 0
        if(level==0) clear(v) else if(affected[v]!=level) {
            val effect=effects.getOrPut(level) {
                RenderEffect.createBlurEffect(level*.48f,level.toFloat(), Shader.TileMode.CLAMP)
            }
            v.setRenderEffect(effect)
            if(affected.put(v,level)==null) v.addOnAttachStateChangeListener(cleanup)
        }
    }
    private val cleanup=object:View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v:View) {}
        override fun onViewDetachedFromWindow(v:View) { clear(v) }
    }
    @Synchronized private fun clear(v:View) {
        if(affected.remove(v)!=null) {
            v.setRenderEffect(null)
            v.removeOnAttachStateChangeListener(cleanup)
        }
    }
    @Synchronized fun release(p:Any) {
        destination.get(p)?.let { applying.remove(System.identityHashCode(it)) }
        val v=container.get(p) as? View ?: return
        if(Looper.myLooper()==Looper.getMainLooper()) clear(v) else v.post { clear(v) }
    }
}
