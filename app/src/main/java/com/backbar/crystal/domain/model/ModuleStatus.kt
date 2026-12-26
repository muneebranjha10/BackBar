package com.backbar.crystal.domain.model

data class ModuleStatus(
    val frameworkActive: Boolean = false,
    val restartNeeded: Boolean = false,
    val safeMode: Boolean = false,
    val settingsScoped: Boolean = false,
    val systemUiScoped: Boolean = false,
    val launcherScoped: Boolean = false,
    val bixbyScoped: Boolean = false,
    val pinHooks: Int? = null,
    val pinMotionEnabled: Boolean = false,
    val pinKeypadDrawn: Boolean = false,
    val pinLayout: String = "",
    val stackHooks: Int? = null,
    val gestureHooks: Int? = null,
    val stackEnabled: Boolean = false,
    val stackDrawn: Boolean = false,
    val pinMaterial: String = ""
)
