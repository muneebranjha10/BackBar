package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.ModuleStatus
import com.backbar.crystal.domain.repository.StatusRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class ObserveModuleStatusUseCase(private val repository: StatusRepository) {
    operator fun invoke(): Flow<ModuleStatus> = combine(repository.framework, repository.hookReport) { framework, report ->
        val active = framework != null
        ModuleStatus(
            frameworkActive = active,
            restartNeeded = active && (report == null || report.isStale(repository.installedApkPath())),
            safeMode = active && report?.safeMode == true,
            settingsScoped = framework?.scope?.contains("com.android.settings") == true
        )
    }
}
