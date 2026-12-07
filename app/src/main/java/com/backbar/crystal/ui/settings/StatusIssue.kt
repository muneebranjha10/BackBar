package com.backbar.crystal.ui.settings

import androidx.compose.ui.graphics.Color
import com.backbar.crystal.domain.model.ModuleStatus
import com.backbar.crystal.ui.theme.Negative
import com.backbar.crystal.ui.theme.Warning

internal fun ModuleStatus.issueColor(): Color? = when {
    !frameworkActive || safeMode -> Negative
    restartNeeded -> Warning
    else -> null
}
