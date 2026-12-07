package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.PerformanceMode
import com.backbar.crystal.domain.repository.SettingsRepository

class SetPerformanceModeUseCase(private val repository: SettingsRepository) {
    suspend operator fun invoke(mode: PerformanceMode) = repository.setPerformance(mode)
}
