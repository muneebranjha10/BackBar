package com.backbar.crystal.domain.model

data class ModuleStatus(
    val frameworkActive: Boolean = false,
    val restartNeeded: Boolean = false,
    val safeMode: Boolean = false,
    val settingsScoped: Boolean = false
)
