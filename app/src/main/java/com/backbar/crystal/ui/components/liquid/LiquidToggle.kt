package com.backbar.crystal.ui.components.liquid

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.backbar.crystal.ui.components.LocalControlsEnabled
import com.backbar.crystal.ui.theme.ToggleOn
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioSwitch

@Composable
fun LiquidToggle(
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    GlasmioSwitch(
        checked = selected, onCheckedChange = onSelect, modifier = modifier,
        enabled = LocalControlsEnabled.current, backdrop = backdrop, onTintColor = ToggleOn
    )
}
