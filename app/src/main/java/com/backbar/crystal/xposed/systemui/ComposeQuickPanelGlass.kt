package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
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
    private val thumbScope=ThreadLocal<Float>()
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
                chain.proceedWithArgs { it[i]=wrapped }
            }
        // Capture the exact native thumb drawing coordinates; no guessed
        // fraction-to-pixel formula or new touch handling.
        count+=HookEnv.findClass(PREFIX+"tiles.BidirectionalBarKt")
            .hookMatching(Regex("drawBidirectionalBarThumb-.*")) { chain ->
                val density=(chain.args.firstOrNull().call("getDensity") as? Number)?.toFloat()
                if(!active(PrefKeys.QS_JELLY_SLIDERS) || density==null || !density.isFinite() || density<=0f)
                    return@hookMatching chain.proceed()
                val old=thumbScope.get()
                thumbScope.set(density)
                try { chain.proceed() } finally { if(old==null)thumbScope.remove() else thumbScope.set(old) }
            }
        count+=HookEnv.findClass("androidx.compose.ui.graphics.AndroidCanvas")
            .hookMatching(Regex("drawRoundRect")) { chain ->
                val result=chain.proceed()
                val d=thumbScope.get() ?: return@hookMatching result
                val canvas=chain.thisObject.field("internalCanvas") as? Canvas ?: return@hookMatching result
                Guard.run("ComposeQuickPanelGlass.thumb",Unit) {
                    val f=chain.args.take(6).map { (it as? Number)?.toFloat() ?: Float.NaN }
                    if(f.size==6 && f.all{it.isFinite()} && canvas.isHardwareAccelerated) {
                        val b=RectF(f[0],f[1],f[2],f[3])
                        if(b.width()>=3*d && b.height()>=3*d && b.width()<=100*d && b.height()<=100*d) {
                            val radius=minOf(f[4],f[5],b.width()/2,b.height()/2).coerceAtLeast(0f)
                            if(radius>0f) {
                                GlassRim.draw(canvas,b,FloatArray(8){radius},d,1f,rim=2.1f,reflection=1.8f)
                                if(!reportedSlider){reportedSlider=true;HookEnv.log("ComposeQuickPanelGlass: native Compose thumb rendered")}
                            }
                        }
                    }
                }
                result
            }
        return count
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
