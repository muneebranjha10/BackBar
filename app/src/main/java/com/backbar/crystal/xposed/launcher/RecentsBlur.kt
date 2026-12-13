package com.backbar.crystal.xposed.launcher

import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import kotlin.math.roundToInt

/** One UI Home firmware's native Recents background preset only. No task image or wallpaper capture. */
internal object RecentsBlur {
    internal fun radius(stock:Int):Int {
        if(stock<=0 || stock>=180) return stock
        return (stock*1.35f).roundToInt().coerceIn(stock,180)
    }
    fun install():Int {
        val type=HookEnv.findClass("com.honeyspace.sdk.RecentScreen") ?: return 0
        val method=type.findMethod("getBlurBackgroundPreset") {
            it.parameterCount==2 && it.returnType.name=="com.honeyspace.sdk.SemBlurInfoWrapper\$PresetConfigure"
        } ?: return 0
        val hook=method.intercept { chain ->
            val stock=chain.proceed() ?: return@intercept null
            if(!ModulePrefs.boolean(PrefKeys.ENABLED,false) || !ModulePrefs.boolean(PrefKeys.LAUNCHER_POPUP,false))
                return@intercept stock
            runCatching {
                val id=stock.call("getId") as? Int ?: return@runCatching stock
                val old=stock.call("getBlurRadius") as? Int ?: return@runCatching stock
                val alpha=stock.call("getAlphaScaleFactor") as? Float ?: return@runCatching stock
                val next=radius(old)
                if(next==old) stock else stock.call("copy",id,next,alpha) ?: stock
            }.getOrDefault(stock)
        }
        HookEnv.log("RecentsBlur: native background preset hook="+(hook!=null))
        return if(hook!=null) 1 else 0
    }
}
