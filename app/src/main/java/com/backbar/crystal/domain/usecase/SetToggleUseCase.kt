package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.repository.SettingsRepository

class SetToggleUseCase(private val repository: SettingsRepository) {
    suspend operator fun invoke(toggle: GlassToggle, enabled: Boolean) = repository.setToggle(toggle, enabled)
}
