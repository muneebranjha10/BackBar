package com.backbar.crystal.xposed.systemui

import android.content.pm.ApplicationInfo
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.RestartGuard
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.report.HookReporter
import java.util.concurrent.atomic.AtomicBoolean

object SystemUiModule {

    const val PACKAGE = "com.android.systemui"

    private val started = AtomicBoolean(false)

    private val installers: List<Pair<String, () -> Int>> = listOf(
        "DisplayRootTracker" to DisplayRootTracker::install,
        "WindowDimTracker" to WindowDimTracker::install,
        "DozeTracker" to DozeTracker::install,
        "ShadeGlass" to ShadeGlass::install,
        "BackGestureGlass" to BackGestureGlass::install,
        "LockscreenCrystalSurfaces" to LockscreenCrystalSurfaces::install,
        "NativeCrystalSwitch" to { NativeCrystalSwitch.install(quickPanelDetails = true) { GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES, false) } },
        "QuickPanelComposeSwitch" to QuickPanelComposeSwitch::install,
        "QuickPanelJellySliders" to QuickPanelJellySliders::install,
        "ComposeQuickPanelGlass" to ComposeQuickPanelGlass::install,
        "ScopedCrystalControls" to ScopedCrystalControls::install
    )

    private val refreshers: List<() -> Unit> = listOf(
        CapturePacing::refresh,
        ShadeGlass::refresh,
        BackGestureGlass::refresh,
        LockscreenCrystalSurfaces::refresh,
        NativeCrystalSwitch::refresh,
        QuickPanelComposeSwitch::refresh,
        QuickPanelJellySliders::refresh,
        ComposeQuickPanelGlass::refresh,
        ScopedCrystalControls::refresh
    )

    fun claim(): Boolean = started.compareAndSet(false, true)

    fun start(info: ApplicationInfo?) {
        ModulePrefs.init(HookEnv.module, info?.deviceProtectedDataDir)
        GlassConfig.reload()
        val safe = RestartGuard.check(info?.deviceProtectedDataDir, ModulePrefs.long(PrefKeys.RESTART_TOKEN, 0L))
        HookReporter.safeMode(safe)
        if (safe) {
            HookEnv.log("Safe mode: SystemUI kept restarting, hooks skipped until restarted from the app")
            startReporter()
            return
        }
        ModulePrefs.addListener {
            GlassConfig.reload()
            refreshAll()
        }

        installers.forEach { (name, install) ->
            try {
                HookEnv.owner = name
                val hooks = install()
                HookReporter.mod(name, hooks)
                HookEnv.log(if (hooks > 0) "$name: $hooks hooks" else "$name: no hooks matched, mod inactive on this build")
            } catch (throwable: Throwable) {
                HookReporter.mod(name, 0)
                HookEnv.log("$name install failed", throwable)
            }
        }
        HookEnv.owner = ""
        fun reportPreview() {
            HookEnv.log("Preview settings: master=${GlassConfig.enabled}, sliders=${ModulePrefs.boolean(PrefKeys.QS_JELLY_SLIDERS,false)}, tiles=${ModulePrefs.boolean(PrefKeys.QS_CRYSTAL_TILES,false)}, clipboard=${ModulePrefs.boolean(PrefKeys.CLIPBOARD_CRYSTAL,false)}")
        }
        reportPreview()
        ModulePrefs.addListener { reportPreview() }
        CapturePacing.start(::refreshAll)
        WindowBlurState.start(ShadeGlass::onBlurChanged)
        startReporter()
    }

    private fun refreshAll() {
        refreshers.forEach { refresh ->
            try {
                refresh()
            } catch (throwable: Throwable) {
                HookEnv.log("Refresh failed", throwable)
            }
        }
    }

    private fun startReporter() {
        try {
            HookReporter.framework(HookEnv.module.frameworkName + " " + HookEnv.module.frameworkVersion)
            HookReporter.start()
        } catch (throwable: Throwable) {
            HookEnv.log("HookReporter start failed", throwable)
        }
    }
}
