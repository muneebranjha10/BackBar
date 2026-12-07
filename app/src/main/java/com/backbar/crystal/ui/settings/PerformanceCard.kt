package com.backbar.crystal.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.BatterySaverAction
import com.backbar.crystal.domain.model.PerformanceMode
import com.backbar.crystal.domain.model.ThermalAction
import com.backbar.crystal.ui.components.GlassContainer

@Composable
internal fun PerformanceCard(
    mode: PerformanceMode,
    saver: BatterySaverAction,
    thermal: ThermalAction,
    enabled: Boolean,
    onOpenMode: () -> Unit,
    onOpenSaver: () -> Unit,
    onOpenThermal: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassContainer(CardShape, modifier.fillMaxWidth(), enabled = enabled) {
        ChoiceRow(stringResource(R.string.performance_normal), stringResource(modeTitle(mode)), onOpenMode)
        RowDivider()
        ChoiceRow(stringResource(R.string.section_battery_saver), stringResource(saverTitle(saver)), onOpenSaver)
        RowDivider()
        ChoiceRow(stringResource(R.string.section_thermal), stringResource(thermalTitle(thermal)), onOpenThermal)
    }
}
