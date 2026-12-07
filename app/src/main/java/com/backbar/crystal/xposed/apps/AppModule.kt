package com.backbar.crystal.xposed.apps

import android.content.pm.ApplicationInfo
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.GlassConfig
import com.backbar.crystal.xposed.systemui.InstallerDialogGlass
import com.backbar.crystal.xposed.systemui.ViewGlassUnderlay
import java.util.concurrent.atomic.AtomicBoolean

object AppModule {
    val PACKAGES = setOf("com.google.android.packageinstaller", "com.android.packageinstaller")
    private val started = AtomicBoolean(false)
    fun claim(): Boolean = started.compareAndSet(false, true)
    fun start(info: ApplicationInfo?) {
        GlassConfig.liveGlass = false
        ModulePrefs.init(HookEnv.module, info?.deviceProtectedDataDir)
        GlassConfig.reload()
        ModulePrefs.addListener {
            GlassConfig.reload()
            InstallerDialogGlass.refresh()
            ViewGlassUnderlay.refresh()
        }
        listOf("ViewGlassUnderlay" to ViewGlassUnderlay::install,
            "InstallerDialogGlass" to InstallerDialogGlass::install).forEach { (name, install) ->
            try {
                HookEnv.owner = name
                HookEnv.log("$name: ${install()} hooks")
            } catch (t: Throwable) {
                HookEnv.log("$name install failed", t)
            }
        }
        HookEnv.owner = ""
    }
}
