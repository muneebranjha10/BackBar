package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.repository.SettingsRepository
import kotlin.math.roundToInt

class SetLevelUseCase(private val repository: SettingsRepository) {
    suspend operator fun invoke(level: GlassLevel, value: Float) =
        repository.setLevel(level, value.coerceIn(level.min, level.max).roundToInt().toFloat())
}
