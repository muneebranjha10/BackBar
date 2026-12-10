package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Paint
import android.animation.ValueAnimator
import android.os.SystemClock
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import android.os.Handler
import android.os.Looper
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.compose.ComposeModifiers
import com.backbar.crystal.xposed.compose.ComposeToolkit
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookMatching
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Actual Samsung Compose QS grid and BidirectionalBar draw entry points.
 * Native content, modifier chain, pointer input and all progress values remain.
 * The overlay is cosmetic until a verified per-node backdrop is available.
 */
internal object ComposeQuickPanelGlass {
    private const val PREFIX="com.android.systemui.samsung.quicksetting.ui."
    private val scopes=WeakHashMap<Any,Boolean>()
    private val drawers=WeakHashMap<Any,Any>()
    private val main=Handler(Looper.getMainLooper())
    private var reportedTile=false
    private var reportedSlider=false
    private data class ThumbContext(val draw:Any,val density:Float,val fraction:Float)
    private val thumbScope=ThreadLocal<ThumbContext>()
    private val thumbMotions=WeakHashMap<Any,JellySliderSpring>()
    private val fallbackPaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var reportedLive=false
    private fun active(key:String)=GlassConfig.enabled && ModulePrefs.boolean(key,false)

    fun install():Int {
        var count=0
        // Hook the exact verified grid tile composable, not arbitrary Compose
        // controls. Do not alter the OEM sizing or any callback.
        count+=HookEnv.findClass(PREFIX+"base.spannablegrid.SpannableGridTileKt")
            .hookMatching(Regex("QuickSettingGridTile-.*")) { chain ->
                val method=chain.executable as Method
                val i=method.parameterTypes.indexOfFirst { it.name==ComposeToolkit.MODIFIER_CLASS }
                val original=chain.args.getOrNull(i) ?: return@hookMatching chain.proceed()
                val drawer=drawers[original] ?: ComposeModifiers.contentProxy("ComposeQuickPanelGlass.tile") { draw ->
                    draw.call("drawContent")
                    if(active(PrefKeys.QS_CRYSTAL_TILES)) Guard.run("ComposeQuickPanelGlass.tile",Unit) {
                        decorateTile(draw)
                    }
                }?.also { drawers[original]=it } ?: return@hookMatching chain.proceed()
                val wrapped=ComposeModifiers.drawWithContent(original,drawer) ?: return@hookMatching chain.proceed()
                chain.proceedWithArgs { args ->
                    args[i]=wrapped
                    ComposeToolkit.clearDefaultBit(method,args,i)
                    // Exact DEX signature: first parameter is Modifier,
                    // two changed masks and one default mask after Composer.
                    val composer=method.parameterTypes.indexOfFirst { it.name==ComposeToolkit.COMPOSER_CLASS }
                    if(i==0 && composer>=0 && args.getOrNull(composer+1) is Int)
                        args[composer+1]=(args[composer+1] as Int) and (7 shl 1).inv()
                }
            }
        // Capture the exact native thumb drawing coordinates; no guessed
        // fraction-to-pixel formula or new touch handling.
        count+=HookEnv.findClass(PREFIX+"tiles.BidirectionalBarKt")
            .hookMatching(Regex("drawBidirectionalBarThumb-.*")) { chain ->
                val draw=chain.args.firstOrNull() ?: return@hookMatching chain.proceed()
                val density=(draw.call("getDensity") as? Number)?.toFloat()
                val fraction=(chain.args.getOrNull(1) as? Float)?.takeIf{it.isFinite()} ?: return@hookMatching chain.proceed()
                if(!active(PrefKeys.QS_JELLY_SLIDERS) || density==null || !density.isFinite() || density<=0f)
                    return@hookMatching chain.proceed()
                val old=thumbScope.get()
                thumbScope.set(ThumbContext(draw,density,fraction))
                try { chain.proceed() } finally { if(old==null)thumbScope.remove() else thumbScope.set(old) }
            }
        count+=HookEnv.findClass("androidx.compose.ui.graphics.AndroidCanvas")
            .hookMatching(Regex("drawRoundRect")) { chain ->
                val result=chain.proceed()
                val scope=thumbScope.get() ?: return@hookMatching result
                val d=scope.density
                val canvas=chain.thisObject.field("internalCanvas") as? Canvas ?: return@hookMatching result
                Guard.run("ComposeQuickPanelGlass.thumb",Unit) {
                    val f=chain.args.take(6).map { (it as? Number)?.toFloat() ?: Float.NaN }
                    if(f.size==6 && f.all{it.isFinite()} && canvas.isHardwareAccelerated) {
                        val b=RectF(f[0],f[1],f[2],f[3])
                        if(b.width()>=d && b.height()>=d && b.width()<=100*d && b.height()<=100*d) {
                            decorateThumb(scope,canvas,b)
                        }
                    }
                }
                result
            }
        return count
    }

    private fun decorateThumb(scope:ThumbContext,canvas:Canvas,native:RectF) {
        val draw=scope.draw
        // Drawing must be in the actual host DrawScope; never sample a
        // detached or different native canvas.
        if(ComposeToolkit.nativeCanvas(draw)!==canvas)return
        val size=(draw.call("getSize-NH-jbRc") as? Long) ?: ComposeToolkit.drawSize(draw) ?: return
        val vw=Float.fromBits((size ushr 32).toInt())
        val vh=Float.fromBits(size.toInt())
        val d=scope.density
        if(!vw.isFinite() || !vh.isFinite() || vw<vh || vw>1200*d || vh>200*d)return
        val node=draw.field("drawNode") ?: return
        val motion=thumbMotions.getOrPut(node){JellySliderSpring()}
        val fraction=scope.fraction.coerceIn(0f,1f)
        // The OEM progress value remains authoritative. Movement drives
        // visual spring stretch; no new gesture or progress listener.
        motion.update(fraction,false,SystemClock.uptimeMillis(),ValueAnimator.areAnimatorsEnabled())
        val cx=native.centerX();val cy=native.centerY()
        val g=NativeSliderGeometry.fit(cx,cy,vw,vh,d,motion.press,motion.stretch) ?: return
        val w=g.width;val h=g.height
        val b=RectF(cx-w/2f,cy-h/2f,cx+w/2f,cy+h/2f)
        val r=minOf(w,h)/2f
        val radii=FloatArray(8){r}
        val style=GlassConfig.surface(PrefKeys.SLIDERS).style.copy(crystal=true,overlay=false,
            refraction=1.65f,reflection=1.4f,rim=1.5f)
        val live=Guard.run("ComposeQuickPanelGlass.liveThumb",false){
            ComposeLiquidGlass.drawSegment(draw,271,b.left,b.top,w,h,radii,0f,0x10FFFFFF,style)
        }
        if(!live) {
            // Visible translucent material fallback, not claimed as refraction.
            fallbackPaint.color=0x38FFFFFF
            canvas.drawRoundRect(b,r,r,fallbackPaint)
        }
        GlassRim.draw(canvas,b,radii,d,1f,rim=2.1f,reflection=1.8f)
        scopes[node]=true
        if(motion.moving)ComposeLiquidGlass.keepFrames(180L)
        if(!reportedSlider){reportedSlider=true;HookEnv.log("ComposeQuickPanelGlass: native Compose thumb rendered (fallback allowed)")}
        if(live&&!reportedLive){reportedLive=true;HookEnv.log("ComposeQuickPanelGlass: verified live thumb frame rendered")}
    }

    private fun decorateTile(draw:Any) {
        val c=ComposeToolkit.nativeCanvas(draw) ?: return
        if(!c.isHardwareAccelerated)return
        val size=ComposeToolkit.drawSize(draw) ?: return
        val w=Float.fromBits((size ushr 32).toInt())
        val h=Float.fromBits(size.toInt())
        val d=(draw.call("getDensity") as? Number)?.toFloat() ?: return
        if(!w.isFinite() || !h.isFinite() || !d.isFinite() || d<=0f || w<24*d || h<24*d ||
            w>600*d || h>300*d)return
        val inset=d
        val b=RectF(inset,inset,w-inset,h-inset)
        val r=minOf(22*d,b.width()/2,b.height()/2)
        GlassRim.draw(c,b,FloatArray(8){r},d,1f,sheen=false,rim=1.9f,reflection=1.5f)
        draw.field("drawNode")?.let { scopes[it]=true }
        if(!reportedTile){reportedTile=true;HookEnv.log("ComposeQuickPanelGlass: native Compose tile rendered")}
    }

    fun refresh() { main.post { scopes.keys.toList().forEach { ComposeToolkit.invalidateDraw(it) } } }
}
