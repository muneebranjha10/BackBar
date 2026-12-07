package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.GlassSettings
import com.backbar.crystal.domain.repository.SettingsRepository

class GetDefaultSettingsUseCase(private val repository: SettingsRepository) {
    operator fun invoke(): GlassSettings = repository.defaults
}
