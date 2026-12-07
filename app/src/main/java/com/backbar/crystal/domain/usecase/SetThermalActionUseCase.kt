package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.ThermalAction
import com.backbar.crystal.domain.repository.SettingsRepository

class SetThermalActionUseCase(private val repository: SettingsRepository) {
    suspend operator fun invoke(action: ThermalAction) = repository.setThermalAction(action)
}
