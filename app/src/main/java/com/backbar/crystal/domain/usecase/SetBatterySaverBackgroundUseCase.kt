package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.BatterySaverBackground
import com.backbar.crystal.domain.repository.SettingsRepository

class SetBatterySaverBackgroundUseCase(private val repository: SettingsRepository) {
    suspend operator fun invoke(background: BatterySaverBackground) = repository.setBatterySaverBackground(background)
}
