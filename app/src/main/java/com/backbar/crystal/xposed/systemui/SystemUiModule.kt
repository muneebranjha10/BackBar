package com.backbar.crystal.xposed.systemui

import android.content.pm.ApplicationInfo
import com.backbar.crystal.BuildConfig
import com.backbar.crystal.xposed.navbar.IosNavBar
import com.backbar.crystal.xposed.navbar.LockscreenHomeIndicator
import com.backbar.crystal.xposed.navbar.NativeFaceSwipe
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.RestartGuard
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.report.HookReporter
import java.util.concurrent.atomic.AtomicBoolean

object SystemUiModule {

    const val PACKAGE = "com.android.systemui"

    private val started = AtomicBoolean(false)

    private val installers = listOf<Pair<String, () -> Int>>(
        "DisplayRootTracker" to DisplayRootTracker::install,
        "WindowDimTracker" to WindowDimTracker::install,
        "DozeTracker" to DozeTracker::install,
        "EclipseCharging" to EclipseCharging::install,
        "AssistantEdge" to AssistantEdge::install,
        "BackGestureGlass" to BackGestureGlass::install,
        "Sensor clearance" to LockClearance::install,
        "PinKeyMotion" to PinKeyMotion::install,
        "IosNavBar" to IosNavBar::install,
        "LockWallpaperTracker" to {
            LockWallpaperTracker.install {
                PinKeyMotion.onBackdropChanged()
                LockscreenHomeIndicator.textureChanged()
                if (GlassConfig.iosNotificationCenter || GlassConfig.lockCardGlass)
                    IosNotificationCards.onWallpaperChanged()
            }
        },
        "WallpaperSurfaceSource" to WallpaperSurfaceSource::install,
        "LiquidBanners" to LiquidBanners::install,
        "LockNotificationStack" to LockNotificationStack::install,
        "IosNotificationCards" to IosNotificationCards::install,
        "LockscreenHomeIndicator" to LockscreenHomeIndicator::install,
        "GlassCenter" to com.backbar.crystal.center.GlassCenter::install,
        "NativeFaceSwipe" to NativeFaceSwipe::install,
        "LockscreenGestureRouter" to LockscreenGestureRouter::install,
        "NativeCrystalSwitch" to { NativeCrystalSwitch.install(quickPanelDetails = true) { GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.CRYSTAL_SWITCHES, false) } },
        "QuickPanelComposeSwitch" to QuickPanelComposeSwitch::install
    ) + if (BuildConfig.HOME_SLIDE_AVAILABLE) listOf<Pair<String, () -> Int>>(
        "HomeCoverStatusBarRoute" to HomeCoverStatusBarRoute::install,
        "AppShadeCover" to AppShadeCover::install,
        "NativeHomeClock" to NativeHomeClock::install,
        "HomeLockWallpaper" to HomeLockWallpaper::install
    ) else emptyList()

    private val refreshers = listOf<() -> Unit>(
        CapturePacing::refresh,
        EclipseCharging::refresh,
        AssistantEdge::refresh,
        BackGestureGlass::refresh,
        PinKeyMotion::refresh,
        IosNavBar::refresh,
        LockNotificationStack::refresh,
        IosNotificationCards::refresh,
        LockscreenHomeIndicator::refresh,
        NativeCrystalSwitch::refresh,
        QuickPanelComposeSwitch::refresh
    ) + if (BuildConfig.HOME_SLIDE_AVAILABLE) listOf<() -> Unit>(
        HomeLockWallpaper::updateEnabled,
        HomeCoverStatusBarRoute::refresh,
        NativeHomeClock::refresh,
        AppShadeCover::refresh
    ) else emptyList()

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
        CapturePacing.start(::refreshAll)
        WindowBlurState.start { IosNotificationCards.refresh() }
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
