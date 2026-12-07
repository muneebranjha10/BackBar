package com.backbar.crystal.ui.settings

import com.backbar.crystal.domain.model.GlassSettings
import com.backbar.crystal.domain.model.ModuleStatus

data class SettingsUiState(
    val settings: GlassSettings = GlassSettings(),
    val defaults: GlassSettings = GlassSettings(),
    val status: ModuleStatus = ModuleStatus(),
    val restart: RestartState = RestartState.IDLE,
    val loaded: Boolean = false
)
