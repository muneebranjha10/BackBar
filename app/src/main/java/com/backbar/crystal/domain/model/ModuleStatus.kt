package com.backbar.crystal.domain.model

data class ModuleStatus(
    val frameworkActive: Boolean = false,
    val restartNeeded: Boolean = false,
    val safeMode: Boolean = false,
    val settingsScoped: Boolean = false,
    val systemUiScoped: Boolean = false,
    val launcherScoped: Boolean = false,
    val pinHooks: Int? = null,
    val stackHooks: Int? = null
)
