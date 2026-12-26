package com.backbar.crystal.xposed

import com.backbar.crystal.BuildConfig
import com.backbar.crystal.data.source.ReportContract
import com.backbar.crystal.xposed.bixby.BixbyGlass
import com.backbar.crystal.xposed.bixby.HomeLens
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.apps.AppModule
import com.backbar.crystal.xposed.apps.SearchBarGlass
import com.backbar.crystal.xposed.apps.DisplayGlassPreference
import com.backbar.crystal.xposed.launcher.LauncherPopupGlass
import com.backbar.crystal.xposed.launcher.FluidUnlock
import com.backbar.crystal.xposed.launcher.LauncherCoverSheet
import com.backbar.crystal.xposed.systemui.SystemUiModule
import com.backbar.crystal.xposed.systemui.LockFrost
import com.backbar.crystal.xposed.systemui.SamsungWallpaperProvider
import com.backbar.crystal.xposed.systemui.NativeCrystalSwitch
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.prefs.ModulePrefs
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

class ModuleMain : XposedModule() {

    private var processName: String? = null
    private val switchSettingsPackages = setOf("com.android.settings", "com.samsung.android.lool", LauncherPopupGlass.PACKAGE)
    private var deviceCareStarted = false
    private val tabClaimed = java.util.concurrent.atomic.AtomicBoolean()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val pkg = param.packageName
        val process = processName ?: android.app.Application.getProcessName()
        val main = process == pkg || process == param.applicationInfo?.processName
        if (!param.isFirstPackage && !(main && (pkg == SamsungTabs.PHONE || pkg == SamsungTabs.CLOCK ||
                pkg in switchSettingsPackages || pkg == ReportContract.BIXBY))) return
        when (param.packageName) {
            // Optional manual LSPosed scope, separate from SystemUI.
            LockFrost.PACKAGE, LockFrost.GEOMETRY -> {
                if (processName != null && processName != param.packageName &&
                    processName?.startsWith(param.packageName + ":") != true) return
                HookEnv.init(this,param.classLoader)
                runCatching { SamsungWallpaperProvider.install(param.packageName) }
                    .onFailure { HookEnv.log("Lock wallpaper texture unavailable",it) }
            }
            ReportContract.BIXBY -> {
                if (processName != null && processName != param.packageName) return
                HookEnv.init(this, param.classLoader)
                runCatching {
                    ModulePrefs.init(this, param.applicationInfo?.deviceProtectedDataDir)
                    BixbyGlass.install()
                }.onFailure { HookEnv.log("Bixby glass unavailable", it) }
            }
            SystemUiModule.PACKAGE -> {
                if (processName != null && processName != SystemUiModule.PACKAGE) return
                if (!SystemUiModule.claim()) return
                HookEnv.init(this, param.classLoader)
                SystemUiModule.start(param.applicationInfo)
            }

            "com.android.settings" -> {
                if (processName != null && processName != param.packageName) return
                HookEnv.init(this, param.classLoader)
                // Settings uses the same provider/remote preference path as SystemUI.
                android.util.Log.i("LiquidBarSwitch", "Settings package ready; process=$processName")
                runCatching { ModulePrefs.init(this, param.applicationInfo?.deviceProtectedDataDir) }
                    .onFailure { android.util.Log.e("LiquidBarSwitch", "Settings prefs init failed", it) }
                val hooks = NativeCrystalSwitch.install(discoverSettingsViews = true) {
                    ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
                        ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES, false)
                }
                ModulePrefs.addListener { NativeCrystalSwitch.refresh() }
                SearchBarGlass.install()
                runCatching { com.backbar.crystal.xposed.apps.SettingsBackground.install() }
                    .onFailure { HookEnv.log("Settings background unavailable", it) }
                DisplayGlassPreference.install()
                HookEnv.log("LiquidBarSwitch Settings: $hooks draw hooks; preferences initialized")
                android.util.Log.i("LiquidBarSwitch", "Settings installed $hooks hooks; master=" + ModulePrefs.boolean(PrefKeys.ENABLED, false) + ", switches=" + ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES, false))
            }
            "com.samsung.android.lool" -> {
                if (processName != null && processName != param.packageName) return
                if (deviceCareStarted) return
                deviceCareStarted = true
                HookEnv.init(this, param.classLoader)
                android.util.Log.i("LiquidBarSwitch", "Device Care package ready; process=$processName")
                runCatching { ModulePrefs.init(this, param.applicationInfo?.deviceProtectedDataDir) }
                    .onFailure { android.util.Log.e("LiquidBarSwitch", "Device Care prefs init failed", it) }
                val hooks = NativeCrystalSwitch.install(discoverSettingsViews = true, useOriginalCompose = false, deviceCare = true) {
                    ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
                        ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES, false)
                }
                ModulePrefs.addListener { NativeCrystalSwitch.refresh() }
                HookEnv.log("LiquidBarSwitch Device Care: $hooks native hooks")
                android.util.Log.i("LiquidBarSwitch", "Device Care installed $hooks hooks; master=" +
                    ModulePrefs.boolean(PrefKeys.ENABLED,false) + ", switches=" +
                    ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES,false))
            }
            "com.android.settings.intelligence" -> {
                if (processName != null && processName != param.packageName) return
                HookEnv.init(this, param.classLoader)
                ModulePrefs.init(this, param.applicationInfo?.deviceProtectedDataDir)
                SearchBarGlass.install()
                NativeCrystalSwitch.install(discoverSettingsViews = true, useOriginalCompose = false) {
                    ModulePrefs.boolean(PrefKeys.ENABLED,false) && ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES,false)
                }
                ModulePrefs.addListener { NativeCrystalSwitch.refresh() }
            }
            SamsungTabs.PHONE, SamsungTabs.CLOCK -> {
                if (!main || !tabClaimed.compareAndSet(false,true)) return
                HookEnv.init(this, param.classLoader)
                runCatching {
                    // Apps use the LSPosed mirror. A private, per-host snapshot
                    // can outlive an update and mask a newly enabled setting.
                    ModulePrefs.init(this,null)
                    HookEnv.log("App scope loaded for $pkg")
                    SamsungTabs.install(pkg)
                }.onFailure { HookEnv.log("App navigation unavailable", it) }
            }
            in AppModule.PACKAGES -> {
                if (processName != null && processName != param.packageName) return
                if (!AppModule.claim()) return
                HookEnv.init(this, param.classLoader)
                AppModule.start(param.applicationInfo)
            }
            LauncherPopupGlass.PACKAGE -> {
                if (!ReportContract.mainHome(param.packageName, process)) return
                if (!LauncherPopupGlass.claim()) return
                HookEnv.init(this, param.classLoader)
                ModulePrefs.init(this, param.applicationInfo?.deviceProtectedDataDir)
                runCatching { com.backbar.crystal.center.HomeFrame.install() }.onFailure { HookEnv.log("Home glass unavailable", it) }
                runCatching { HomeLens.install() }
                    .onFailure { HookEnv.log("Home lens unavailable", it) }
                if (BuildConfig.HOME_SLIDE_AVAILABLE) {
                    runCatching { LauncherCoverSheet.install() }
                        .onFailure { HookEnv.log("LauncherCoverSheet install failed", it) }
                }
                runCatching { FluidUnlock.install() }
                    .onFailure { HookEnv.log("FluidUnlock install failed", it) }
                runCatching { LauncherPopupGlass.start() }
                    .onFailure { HookEnv.log("LauncherPopupGlass install failed", it) }
                runCatching { SearchBarGlass.install() }
                    .onFailure { HookEnv.log("Finder glass unavailable", it) }
                NativeCrystalSwitch.install(discoverSettingsViews = true, useOriginalCompose = false) {
                    ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
                        ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES, false)
                }
                ModulePrefs.addListener { NativeCrystalSwitch.refresh() }
            }
            else -> {
                // Only packages explicitly selected by the user in LSPosed reach this path.
                if (param.packageName == "android" || param.packageName == "com.backbar.crystal" ||
                    param.applicationInfo?.uid == 1000 && param.packageName != "com.android.settings") return
                if (processName != null && processName != param.packageName) return
                HookEnv.init(this, param.classLoader)
                NativeCrystalSwitch.startStandalone()
            }
        }
    }
}
