package io.github.muneebranjha10.hypemotion

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Method

class HypeModule : XposedModule() {
    private var process: String? = null
    @Volatile private var installed=false
    @Volatile private var healthy=true
    @Volatile private var on=false
    @Volatile private var effects=true
    private var prefs: SharedPreferences?=null
    private val listener=SharedPreferences.OnSharedPreferenceChangeListener { p,_ -> refresh(p) }

    override fun onModuleLoaded(param:ModuleLoadedParam) { process=param.processName }
    private fun refresh(p:SharedPreferences) {
        runCatching {
            effects=p.getBoolean("effects",true)
            on=p.getBoolean("enabled",false)
        }.onFailure { on=false }
    }
    private fun connect(attempt:Int=0) {
        runCatching {
            val p=getRemotePreferences(GROUP)
            prefs=p
            p.registerOnSharedPreferenceChangeListener(listener)
            refresh(p)
        }.onFailure {
            if(attempt<3) Handler(Looper.getMainLooper()).postDelayed({connect(attempt+1)},1500L)
            else Log.w(TAG,"Settings unavailable. Leaving stock animations enabled.",it)
        }
    }

    private fun before(m:Method,cleanup:Boolean=false, callback:(Any)->Unit) {
        hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
            val owner=chain.thisObject
            if(owner!=null && installed && (healthy || cleanup)) {
                try { callback(owner) } catch (e:Throwable) {
                    if(healthy) Log.e(TAG,"Disabled for this launcher session at "+m.name,e)
                    healthy=false
                }
            }
            // Never intercept finish, acknowledgement, input or cancellation callbacks.
            chain.proceed()
        }
    }
    override fun onPackageReady(param:PackageReadyParam) {
        if(installed || param.packageName!=HOME || (process!=null && process!=HOME)) return
        val loader=param.classLoader
        runCatching {
            val a=Adapter(loader,{healthy && on},{effects})
            before(a.reset,true,a::release)
            before(a.apply,callback=a::beforeApply)
            before(a.crop,callback=a::beforeCrop)
            before(a.prepare,callback=a::prepareValue)
            installed=true
        }.onFailure { Log.w(TAG,"Incompatible launcher. Keeping Samsung animations.",it) }
        if(!installed) return
        // Use Samsung's own high-end wallpaper path. Never enable unsupported blur layers.
        runCatching {
            val profile=loader.loadClass("com.honeyspace.transition.data.open.HighEndOpenParams")
            for(name in listOf("getWallpaperScale","getHomeScale")) {
                hook(profile.getDeclaredMethod(name)).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val original=chain.proceed()
                        if(healthy && on && effects && original is Float) 1.142f else original
                    }
            }
        }.onFailure { Log.i(TAG,"Native zoom profile unavailable. Using stock zoom.") }
        Handler(Looper.getMainLooper()).post { connect() }
        Log.i(TAG,"One UI Home transition methods attached")
    }
}
