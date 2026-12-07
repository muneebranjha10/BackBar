package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.BatterySaverAction
import com.backbar.crystal.domain.repository.SettingsRepository

class SetBatterySaverActionUseCase(private val repository: SettingsRepository) {
    suspend operator fun invoke(action: BatterySaverAction) = repository.setBatterySaverAction(action)
}
