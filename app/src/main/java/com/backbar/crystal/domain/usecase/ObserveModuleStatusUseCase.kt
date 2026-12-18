package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.ModuleStatus
import com.backbar.crystal.domain.repository.StatusRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class ObserveModuleStatusUseCase(private val repository: StatusRepository) {
    operator fun invoke(): Flow<ModuleStatus> = combine(repository.framework, repository.hookReport) { framework, report ->
        val active = framework != null
        val current = report?.takeUnless { it.isStale(repository.installedApkPath()) }
        fun count(name: String) = current?.mods?.find { it.name == name }?.let {
            if (it.broken) 0 else it.hooks
        }
        ModuleStatus(
            frameworkActive = active,
            restartNeeded = active && current == null,
            safeMode = active && report?.safeMode == true,
            settingsScoped = framework?.scope?.contains("com.android.settings") == true,
            systemUiScoped = framework?.scope?.contains("com.android.systemui") == true,
            launcherScoped = framework?.scope?.contains("com.sec.android.app.launcher") == true,
            bixbyScoped = framework?.scope?.contains(com.backbar.crystal.data.source.ReportContract.BIXBY) == true,
            pinHooks = count("PinKeyMotion"),
            pinMotionEnabled = current?.pinMotionEnabled == true,
            pinKeypadDrawn = current?.pinKeypadDrawn == true,
            pinLayout = current?.pinLayout.orEmpty(),
            pinMaterial = current?.pinMaterial.orEmpty(),
            stackHooks = count("LockNotificationStack"),
            gestureHooks = count("LockscreenGestureRouter"),
            stackEnabled = current?.stackEnabled == true,
            stackDrawn = current?.stackDrawn == true
        )
    }
}
