package com.backbar.crystal.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.ui.components.GlassContainer
import com.backbar.crystal.ui.components.LocalBackdrop
import com.backbar.crystal.ui.components.PageScaffold
import com.backbar.crystal.ui.components.liquid.LiquidToggle
import com.backbar.crystal.ui.theme.Accent
import com.backbar.crystal.ui.theme.OnInk
import com.backbar.crystal.ui.theme.OnInkMuted

private val Panel = RoundedCornerShape(20.dp)
private val Tile = RoundedCornerShape(14.dp)

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpen: (GlassPage) -> Unit,
    onOpenStatus: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenLicenses: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    val enabled = state.settings.isOn(GlassToggle.ENABLED)
    val active = state.status.frameworkActive && !state.status.safeMode
    val effects = listOf(GlassPage.BACK_GESTURE, GlassPage.NOTIFICATIONS, GlassPage.BACKGROUND, GlassPage.INSTALLER_DIALOGS)
    val count = effects.count { state.settings.isOn(it.toggle!!) } +
        (if (state.settings.isOn(GlassToggle.LAUNCHER_POPUP)) 1 else 0)

    PageScaffold(title = "LiquidBar") {
        item(key = "hero") {
            GlassContainer(Panel, Modifier.fillMaxWidth(), tint = { Color(0xFF182822).copy(alpha = .80f) }) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(68.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text("LIQUID ENGINE", color = Accent, style = MaterialTheme.typography.labelMedium)
                            Text(if (enabled) "Effects enabled" else "Engine disabled", color = OnInk,
                                style = MaterialTheme.typography.headlineSmall)
                        }
                        LiquidToggle(enabled, { viewModel.onToggle(GlassToggle.ENABLED, it) }, LocalBackdrop.current)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Metric(if (enabled) "$count / 5" else "0 / 5", "Surfaces enabled", Modifier.weight(1f))
                        Metric(stringResource(modeTitle(state.settings.performance)), "Capture profile", Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth().clickable(onClick = onOpenStatus).padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(if (active) Accent else Color(0xFFFFBA80), CircleShape))
                        Text(if (active) "Framework connected" else "Check module status",
                            color = OnInkMuted, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Text("Details  ›", color = Accent, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (state.status.restartNeeded || state.status.safeMode) {
            item(key = "restart") { RestartBanner(state.restart, state.status.safeMode, viewModel::onRestart) }
        }
        if (!state.loaded) {
            item { Text("Loading module settings…", color = OnInkMuted, style = MaterialTheme.typography.bodyMedium) }
            return@PageScaffold
        }
        item(key = "system_label") { GroupLabel("01  /  SYSTEM SURFACES") }
        item(key = "system") {
            GlassContainer(Panel, Modifier.fillMaxWidth(), enabled = enabled) {
                EffectRow("Back gesture", "Crystal edge lens", state.settings.isOn(GlassToggle.BACK_GESTURE),
                    { viewModel.onToggle(GlassToggle.BACK_GESTURE, it) }, { onOpen(GlassPage.BACK_GESTURE) })
                RowDivider()
                EffectRow("Notification cards", "Refraction and reflections", state.settings.isOn(GlassToggle.NOTIFICATIONS),
                    { viewModel.onToggle(GlassToggle.NOTIFICATIONS, it) }, { onOpen(GlassPage.NOTIFICATIONS) })
                RowDivider()
                EffectRow("Notification shade", "Background transparency", state.settings.isOn(GlassToggle.SHADE_BACKGROUND),
                    { viewModel.onToggle(GlassToggle.SHADE_BACKGROUND, it) }, { onOpen(GlassPage.BACKGROUND) })
            }
        }
        item(key = "popup_label") { GroupLabel("02  /  MENUS & DIALOGS") }
        item(key = "popups") {
            GlassContainer(Panel, Modifier.fillMaxWidth(), enabled = enabled) {
                EffectRow("Launcher menu", "Long-press app shortcuts", state.settings.isOn(GlassToggle.LAUNCHER_POPUP),
                    { viewModel.onToggle(GlassToggle.LAUNCHER_POPUP, it) }, null)
                RowDivider()
                EffectRow("Installer dialogs", "Install and uninstall prompts", state.settings.isOn(GlassToggle.INSTALLER_DIALOGS),
                    { viewModel.onToggle(GlassToggle.INSTALLER_DIALOGS, it) }, { onOpen(GlassPage.INSTALLER_DIALOGS) })
            }
        }
        item(key = "tuning_label") { GroupLabel("03  /  ENGINE & COMMUNITY") }
        item(key = "utilities") {
            GlassContainer(Panel, Modifier.fillMaxWidth()) {
                ChoiceRow("Liquid Glass Optimizer", "Frame pacing · battery · thermal") { onOpen(GlassPage.PERFORMANCE) }
                RowDivider()
                ChoiceRow("Diagnostics", "Module scope and hook status", onOpenStatus)
                RowDivider()
                ChoiceRow("S23_Hype", "Creator and Telegram channel", onOpenAbout)
                RowDivider()
                ChoiceRow("Open-source licenses", "Upstream credits and source", onOpenLicenses)
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(text, color = Accent, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
}

@Composable
private fun Metric(value: String, title: String, modifier: Modifier) {
    Column(modifier.background(Color.Black.copy(alpha = .24f), Tile)
        .border(1.dp, Color.White.copy(alpha = .08f), Tile).padding(12.dp)) {
        Text(value, color = OnInk, style = MaterialTheme.typography.titleLarge)
        Text(title, color = OnInkMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun EffectRow(title: String, summary: String, checked: Boolean,
    onChecked: (Boolean) -> Unit, onOpen: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(end = 10.dp, top = 5.dp, bottom = 5.dp)) {
            Text(title + if (onOpen != null) "  ›" else "", color = OnInk, style = MaterialTheme.typography.titleMedium)
            Text(summary, color = OnInkMuted, style = MaterialTheme.typography.bodySmall)
        }
        LiquidToggle(checked, onChecked, LocalBackdrop.current)
    }
}
