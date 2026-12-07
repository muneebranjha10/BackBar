package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.GlassSettings
import com.backbar.crystal.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

class ObserveSettingsUseCase(private val repository: SettingsRepository) {
    operator fun invoke(): Flow<GlassSettings> = repository.settings
}
