package com.backbar.crystal.domain.repository

import com.backbar.crystal.domain.model.BatterySaverAction
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.GlassPreset
import com.backbar.crystal.domain.model.GlassSettings
import com.backbar.crystal.domain.model.GlassSurface
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.PerformanceMode
import com.backbar.crystal.domain.model.StyleParam
import com.backbar.crystal.domain.model.BatterySaverBackground
import com.backbar.crystal.domain.model.ThermalAction
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<GlassSettings>
    val defaults: GlassSettings
    suspend fun applyRecommendedGlass(preset: GlassPreset = GlassPreset.CRYSTAL): Boolean
    suspend fun setToggle(toggle: GlassToggle, enabled: Boolean)
    suspend fun setLevel(level: GlassLevel, value: Float)
    suspend fun setStyle(param: StyleParam, value: Float)
    suspend fun setStyleOverride(surface: GlassSurface, param: StyleParam, value: Float?)
    suspend fun setPerformance(mode: PerformanceMode)
    suspend fun setBatterySaverAction(action: BatterySaverAction)
    suspend fun setThermalAction(action: ThermalAction)
    suspend fun setBatterySaverBackground(background: BatterySaverBackground)
}
