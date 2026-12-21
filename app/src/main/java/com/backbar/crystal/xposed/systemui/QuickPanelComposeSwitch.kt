package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import androidx.core.graphics.ColorUtils
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.findField
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Verified One UI SystemUI DEX: DetailPageKt.DetailSwitch,
 * ViewDetailPageKt.DetailSwitch and BluetoothDetailContentKt.AutoOnSection
 * all use SecQsSwitchKt.SecQsSwitch, which delegates to SeslSwitch.
 * Decorate ONLY the host modifier. The OEM composer, checked state, callbacks,
 * semantics, drag gestures, haptics and network logic remain untouched.
 * All reflection and proxies use the host's Compose ABI, not module Compose.
 */
internal object QuickPanelComposeSwitch {
    private const val TAG = "LiquidBarSwitch"
    private val scope = ThreadLocal<Any>()
    private val skins = WeakHashMap<Any, Skin>()
    private val main = Handler(Looper.getMainLooper())
    private var api: Api? = null
    private var reported = false

    private class Api(
        val modifier: Class<*>, val function: Class<*>, val unit: Any,
        val size: Method, val drawWithContent: Method, val newState: Method,
        val getState: Method, val setState: Method, val getSize: Method,
        val getContext: Method, val getCanvas: Method,
        val canvasField: java.lang.reflect.Field, val density: Method,
        val direction: Method, val drawContent: Method
    )

    private fun method(type: String,name: String, count: Int): Method =
        requireNotNull(HookEnv.findClass(type)?.findMethod(name) { it.parameterCount==count })

    private fun resolve(): Api {
        val modifier=requireNotNull(HookEnv.findClass("androidx.compose.ui.Modifier"))
        val fn=requireNotNull(HookEnv.findClass("kotlin.jvm.functions.Function1"))
        val unit=requireNotNull(HookEnv.findClass("kotlin.Unit")).getField("INSTANCE").get(null)!!
        val ds="androidx.compose.ui.node.LayoutNodeDrawScope"
        return Api(modifier,fn,unit,
            method("androidx.compose.foundation.layout.SizeKt","size-VpY3zN4",3),
            method("androidx.compose.ui.draw.DrawModifierKt","drawWithContent",2),
            method("androidx.compose.runtime.SnapshotStateKt","mutableStateOf\$default",1),
            method("androidx.compose.runtime.State","getValue",0),
            method("androidx.compose.runtime.MutableState","setValue",1),
            method(ds,"getSize-NH-jbRc",0),method(ds,"getDrawContext",0),
            method("androidx.compose.ui.graphics.drawscope.CanvasDrawScope\$drawContext\$1","getCanvas",0),
            requireNotNull(HookEnv.findClass("androidx.compose.ui.graphics.AndroidCanvas")?.findField("internalCanvas")),
            method(ds,"getDensity",0),method(ds,"getLayoutDirection",0),method(ds,"drawContent",0))
    }

    fun install(): Int {
        val a=runCatching { resolve() }.getOrElse {
            HookEnv.log("QuickPanelComposeSwitch: unsupported host ABI; stock retained",it)
            return 0
        }
        api=a
        val switchType=HookEnv.findClass("com.samsung.sesl.compose.component.SwitchKt") ?: return 0
        val sesl=switchType.findMethod("SeslSwitch") { m ->
            val p=m.parameterTypes
            p.size==9 && p[0]==Boolean::class.javaPrimitiveType && p[1]==a.function &&
                p[2]==a.modifier && p[3]==Boolean::class.javaPrimitiveType &&
                p[6].name=="androidx.compose.runtime.Composer"
        } ?: return 0
        // Resolve the concrete content lambda, including when Compose restarts
        // it independently of the outer SecQsSwitch function.
        val lambda=HookEnv.findClass("com.android.systemui.samsung.quicksetting.ui.common.uielement.SecQsSwitchKt\$\$ExternalSyntheticLambda0")
            ?.findMethod("invoke") { it.parameterCount==2 } ?: return 0
        val entry=HookEnv.findClass("com.android.systemui.samsung.quicksetting.ui.common.uielement.SecQsSwitchKt")
            ?.findMethod("SecQsSwitch") { it.parameterCount==7 }
        var count=0
        for (m in listOfNotNull(lambda,entry).distinct()) {
            if(m.intercept { chain ->
                val old=scope.get()
                val owner=chain.thisObject ?: old
                if(owner!=null) scope.set(owner)
                try { chain.proceed() } finally {
                    if(old==null)scope.remove() else scope.set(old)
                }
            }!=null)count++
        }
        if(count==0)return 0
        if(sesl.intercept { chain ->
            val owner=scope.get() ?: return@intercept chain.proceed()
            if(!NativeCrystalSwitch.switchesEnabled() || Looper.myLooper()!=Looper.getMainLooper())
                return@intercept chain.proceed()
            val original=chain.args[2] ?: return@intercept chain.proceed()
            val checked=chain.args[0] as? Boolean ?: return@intercept chain.proceed()
            val enabled=chain.args[3] as? Boolean ?: return@intercept chain.proceed()
            // The verified wrapper supplies a remembered interaction source.
            // It provides a stable identity across recompositions.
            val key=chain.args[5] ?: owner
            val modified=runCatching {
                val skin=skins.getOrPut(key) { Skin(a,checked) }
                skin.updateState(checked,enabled)
                val sized=a.size.invoke(null,original,88f,48f) ?: return@runCatching null
                a.drawWithContent.invoke(null,sized,skin.callback)
            }.onFailure {
                if(!reported) { reported=true; HookEnv.log("QuickPanelComposeSwitch: modifier fallback",it) }
            }.getOrNull() ?: return@intercept chain.proceed()
            // All original parameters and composer groups preserved. Only the
            // modifier argument becomes an extended drawing modifier.
            chain.proceedWithArgs { args ->
                args[2]=modified
                // Modifier is a supplied value. Clear its default-mask bit.
                args[8]=(args[8] as Int) and (1 shl 2).inv()
                // Clear modifier's changed-mask bits so host computes them.
                args[7]=(args[7] as Int) and (7 shl 7).inv()
            }
        }!=null)count++ else return count
        val interaction=HookEnv.findClass("androidx.compose.foundation.interaction.MutableInteractionSourceImpl")
        for(name in listOf("emit","tryEmit")) {
            val m=interaction?.findMethod(name) { it.parameterCount==(if(name=="emit")2 else 1) } ?: continue
            if(m.intercept { chain ->
                val result=chain.proceed()
                val key=chain.thisObject
                val event=chain.args.firstOrNull()
                if(key!=null && event!=null && (name!="tryEmit" || result==true)) {
                    val n=event.javaClass.name
                    val value=when(n) {
                        "androidx.compose.foundation.interaction.PressInteraction\$Press",
                        "com.samsung.sesl.compose.foundation.interaction.SeslTouchInteraction\$Press" -> true
                        "androidx.compose.foundation.interaction.PressInteraction\$Release",
                        "androidx.compose.foundation.interaction.PressInteraction\$Cancel",
                        "com.samsung.sesl.compose.foundation.interaction.SeslTouchInteraction\$Release",
                        "com.samsung.sesl.compose.foundation.interaction.SeslTouchInteraction\$Cancel" -> false
                        else -> null
                    }
                    if(value!=null) {
                        if(Looper.myLooper()==Looper.getMainLooper()) skins[key]?.setHeld(value)
                        else main.post { skins[key]?.setHeld(value) }
                    }
                }
                result
            }!=null)count++
        }
        HookEnv.log("QuickPanelComposeSwitch: $count scoped Compose hooks")
        return count
    }

    fun refresh() {
        main.post { skins.values.toList().forEach { it.pulse() } }
    }

    private class Skin(val a: Api, initial: Boolean) {
        var checked=initial
        var enabled=true
        private var held=false
        private var lastPress=0L
        private val motion=NativeToggleMotion(initial)
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val node=RenderNode("LiquidBarQuickPanelSwitch")
        private val state=requireNotNull(a.newState.invoke(null,0))
        private var revision=0
        private var pending=false
        private var failed=false
        private var logged=false

        val callback: Any=Proxy.newProxyInstance(a.function.classLoader ?: HookEnv.classLoader,
            arrayOf(a.function)) { proxy,m,args ->
            when(m.name) {
                "invoke" -> {
                    val draw=args?.firstOrNull()
                    if(draw!=null) {
                        val success=runCatching { render(draw) }.getOrElse {
                            if(!failed) { failed=true; android.util.Log.w(TAG,"Quick panel Compose draw fallback",it) }
                            false
                        }
                        // Stock is drawn exactly once if disabled or unsupported.
                        if(!success)a.drawContent.invoke(draw)
                    }
                    a.unit
                }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy===args?.firstOrNull()
                "toString" -> "LiquidBarQuickPanelDraw"
                else -> null
            }
        }

        fun updateState(newChecked: Boolean, newEnabled: Boolean) {
            if (checked == newChecked && enabled == newEnabled) return
            checked = newChecked
            enabled = newEnabled
            if (!enabled) held = false
            // Avoid a snapshot write during the host's composition. Invalidate
            // the draw node after the composition returns, even if the modifier
            // compares equal and the native state animation is skipped.
            main.post { pulse() }
        }

        fun setHeld(value:Boolean) {
            if(held==value)return
            held=value
            if(value)lastPress=SystemClock.uptimeMillis()
            pulse()
        }

        fun pulse() {
            runCatching { a.setState.invoke(state,++revision) }
        }

        private fun nextFrame() {
            if(pending)return
            pending=true
            Choreographer.getInstance().postFrameCallback {
                pending=false
                if(NativeCrystalSwitch.switchesEnabled())pulse()
            }
        }

        private fun render(draw:Any):Boolean {
            // A host snapshot read in the draw phase invalidates only drawing.
            a.getState.invoke(state)
            if(failed || !NativeCrystalSwitch.switchesEnabled())return false
            val packed=a.getSize.invoke(draw) as Long
            val vw=Float.fromBits((packed ushr 32).toInt())
            val vh=Float.fromBits(packed.toInt())
            val density=(a.density.invoke(draw) as Number).toFloat()
            if(!vw.isFinite() || !vh.isFinite() || !density.isFinite() ||
                minOf(vw,vh,density)<=0f || vw>2048f || vh>2048f)return false
            val ctx=a.getContext.invoke(draw) ?: return false
            val hostCanvas=a.getCanvas.invoke(ctx) ?: return false
            val canvas=a.canvasField.get(hostCanvas) as? Canvas ?: return false
            if(!canvas.isHardwareAccelerated)return false
            val rtl=a.direction.invoke(draw).toString()=="Rtl"
            val w=minOf(ToggleSpec.TRACK_W*density,vw,vh*ToggleSpec.TRACK_W/ToggleSpec.TRACK_H)
            val h=w*ToggleSpec.TRACK_H/ToggleSpec.TRACK_W
            if(w<32f*density)return false
            val x=(vw-w)/2f; val y=(vh-h)/2f
            val now=SystemClock.uptimeMillis()
            // Safety cap for an abandoned host interaction. Native release
            // and cancellation normally arrive immediately.
            if(held && now-lastPress>5000L)held=false
            val animate=enabled && ValueAnimator.areAnimatorsEnabled()
            motion.update(checked,enabled && held,false,if(checked)1f else 0f,now,animate)
            val sample=motion.sample()
            val f=if(animate)sample.value.coerceIn(0f,1f) else if(checked)1f else 0f
            val tint=NativeCrystalSwitch.glassTintAmount()
            val color=ColorUtils.blendARGB(0xFF59595E.toInt(),
                if(NativeCrystalSwitch.greenSwitches())ToggleSpec.GREEN_ON else ToggleSpec.BLUE_ON,f)
            val track=ColorUtils.setAlphaComponent(color,
                (255f*GlobalGlassTint.opacity(Color.alpha(color)/255f,tint)).roundToInt().coerceIn(0,255))
            val opacity=if(enabled)1f else .38f
            val night=Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
            val base=if(night)0xFF25232D.toInt() else 0xFFF3F2F6.toInt()
            // Prepare the complete replacement off the host canvas. On any
            // error the stock switch is rendered, never a half-masked control.
            node.setPosition(0,0,vw.roundToInt().coerceAtLeast(1),vh.roundToInt().coerceAtLeast(1))
            val record=node.beginRecording()
            try {
                paint.color=track
                paint.alpha=(Color.alpha(track)*opacity).roundToInt().coerceIn(0,255)
                record.drawRoundRect(x,y,x+w,y+h,h/2f,h/2f,paint)
                motion.optics.draw(record,x,y,w,h,f,
                    if(animate)sample.pressProgress else 0f,
                    if(animate)sample.scaleX else 1f,if(animate)sample.scaleY else 1f,
                    if(animate)sample.velocity else 0f,track,base,opacity,rtl,vw,vh,tint)
            } finally { node.endRecording() }
            canvas.drawRenderNode(node)
            if(animate && (motion.moving(now)||held))nextFrame()
            if(!logged) { logged=true; android.util.Log.i(TAG,"Quick panel Compose crystal switch drawn") }
            return true
        }
    }
}
