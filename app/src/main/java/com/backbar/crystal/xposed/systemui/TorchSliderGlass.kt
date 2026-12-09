package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.compose.ComposeModifiers
import com.backbar.crystal.xposed.compose.ComposeToolkit
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import java.util.WeakHashMap

/** Only the verified Torch thumb template. The native track, ticks and input stay intact. */
internal object TorchSliderGlass {
    private const val TORCH = "com.android.systemui.samsung.quicksetting.ui.details.flashlight.FlashlightDetailContentKt"
    private val scope = ThreadLocal<Boolean>()
    private val skins = WeakHashMap<Any, Skin>()
    private val main = Handler(Looper.getMainLooper())
    private fun active() = GlassConfig.enabled && GlassConfig.dialogs && !DozeTracker.isDozing

    fun install(): Int {
        val outer = HookEnv.findClass(TORCH)?.findMethod("FlashlightDetailContent") { it.parameterCount == 3 } ?: return 0
        val thumb = HookEnv.findClass("com.samsung.sesl.compose.template.SeslLevelSliderTemplate\$Thumb")
            ?.findMethod("Level") { m ->
                m.parameterCount == 6 && m.parameterTypes[2].name == ComposeToolkit.MODIFIER_CLASS
            } ?: return 0
        var count = 0
        if (outer.intercept { chain ->
            val old = scope.get()
            scope.set(true)
            try { chain.proceed() } finally { if(old == null) scope.remove() else scope.set(old) }
        } != null) count++ else return 0
        if (thumb.intercept { chain ->
            val key = chain.args.getOrNull(1) ?: return@intercept chain.proceed()
            if (scope.get() != true && !skins.containsKey(key)) return@intercept chain.proceed()
            val modifier = chain.args.getOrNull(2) ?: return@intercept chain.proceed()
            val skin = skins.getOrPut(key) { Skin() }
            skin.enabled = chain.args.getOrNull(3) as? Boolean ?: true
            val colors = chain.args[0].field("colors")
            skin.track = (colors.field("trackColor") as? Long)?.let { ComposeToolkit.toArgb(it) } ?: 0xFF777777.toInt()
            val original = skin.original(modifier)
            val drawer = skin.drawer ?: ComposeModifiers.contentProxy("TorchSliderGlass.thumb") { draw ->
                if (!skin.render(draw)) draw.call("drawContent")
            }?.also { skin.drawer = it } ?: return@intercept chain.proceed()
            val modified = ComposeModifiers.drawWithContent(original,drawer) ?: return@intercept chain.proceed()
            skin.lastModified = java.lang.ref.WeakReference(modified)
            skin.lastOriginal = java.lang.ref.WeakReference(original)
            chain.proceedWithArgs { args ->
                args[2] = modified
                args[5] = (args[5] as Int) and (7 shl 7).inv()
            }
        } != null) count++ else return count
        val source = HookEnv.findClass("androidx.compose.foundation.interaction.MutableInteractionSourceImpl")
        for (name in listOf("emit","tryEmit")) {
            val method = source?.findMethod(name) { it.parameterCount == if(name=="emit") 2 else 1 } ?: continue
            if (method.intercept { chain ->
                val result = chain.proceed()
                val event = chain.args.firstOrNull()?.javaClass?.name.orEmpty()
                val held = when {
                    event.endsWith("PressInteraction\$Press") || event.endsWith("DragInteraction\$Start") ||
                        event.endsWith("SeslTouchInteraction\$Press") -> true
                    event.endsWith("PressInteraction\$Release") || event.endsWith("PressInteraction\$Cancel") ||
                        event.endsWith("DragInteraction\$Stop") || event.endsWith("DragInteraction\$Cancel") ||
                        event.endsWith("SeslTouchInteraction\$Release") || event.endsWith("SeslTouchInteraction\$Cancel") -> false
                    else -> null
                }
                if(held != null && (name != "tryEmit" || result == true)) {
                    val key = chain.thisObject
                    main.post { skins[key]?.let { it.held = held; it.invalidate() } }
                }
                result
            } != null) count++
        }
        HookEnv.log("TorchSliderGlass: $count hooks; native ticks preserved")
        return count
    }

    private class Skin {
        val motion = TorchThumbMotion()
        val thumb = KyantThumb()
        var enabled = true
        var held = false
        var track = 0xFF777777.toInt()
        var drawer: Any? = null
        var lastModified: java.lang.ref.WeakReference<Any>? = null
        var lastOriginal: java.lang.ref.WeakReference<Any>? = null
        private var node = java.lang.ref.WeakReference<Any>(null)
        private var pending = false
        fun original(passed: Any): Any = if(lastModified?.get() === passed) lastOriginal?.get() ?: passed else passed
        fun invalidate() { node.get()?.let { ComposeToolkit.invalidateDraw(it) } }
        fun render(draw: Any): Boolean {
            node = java.lang.ref.WeakReference(draw.field("drawNode"))
            if (!active()) return false
            val canvas = ComposeToolkit.nativeCanvas(draw) ?: return false
            val packed = ComposeToolkit.drawSize(draw) ?: return false
            val w = Float.fromBits((packed ushr 32).toInt())
            val h = Float.fromBits(packed.toInt())
            val d = (draw.call("getDensity") as? Number)?.toFloat() ?: return false
            if (!canvas.isHardwareAccelerated || !w.isFinite() || !h.isFinite() || !d.isFinite() ||
                minOf(w,h,d)<=0f || maxOf(w,h)>80f*d) return false
            val position = com.backbar.crystal.xposed.glass.ComposeLiquidGlass.screenPosition(draw)
            val x = position?.let { Float.fromBits((it ushr 32).toInt()) }
            motion.update(x?.takeIf { it.isFinite() }?.div(240f*d),held && enabled && ValueAnimator.areAnimatorsEnabled(),SystemClock.uptimeMillis())
            val color = if(ModulePrefs.boolean(PrefKeys.SWITCH_COLOR_GREEN,false)) ToggleSpec.GREEN_ON else ToggleSpec.BLUE_ON
            val save = canvas.save()
            try {
                thumb.drawSliderThumb(canvas,w,h,true,
                    draw.call("getLayoutDirection")?.toString()!="Rtl",
                    motion.press,d,color,track,0xFF25252C.toInt(),if(enabled) 1f else .38f,
                    appScaleX=motion.scaleX,appScaleY=motion.scaleY,appVelocity=motion.velocity)
            } finally { canvas.restoreToCount(save) }
            if (motion.animating && !pending) {
                pending=true
                Choreographer.getInstance().postFrameCallback { pending=false; invalidate() }
            }
            return true
        }
    }

    fun refresh() { main.post { skins.values.toList().forEach { it.invalidate() } } }
}
