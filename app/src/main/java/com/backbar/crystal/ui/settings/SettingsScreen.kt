package com.backbar.crystal.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.ui.components.*
import com.backbar.crystal.ui.components.liquid.LiquidToggle

private val Panel = RoundedCornerShape(20.dp)
private val Silver = Color(0xFFD5E0F7)
private val Muted = Color(0xFFA6A8B1)

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpen: (GlassPage) -> Unit,
    onOpenStatus: () -> Unit, onOpenAbout: () -> Unit, onOpenLicenses: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) { viewModel.onResume(); onPauseOrDispose { } }
    val enabled = state.settings.isOn(GlassToggle.ENABLED)
    val active = state.status.frameworkActive && !state.status.safeMode
    PageScaffold(title = "LiquidBar") {
        if (state.status.restartNeeded || state.status.safeMode) item(key = "restart") {
            RestartBanner(state.restart, state.status.safeMode, viewModel::onRestart)
        }
        if (!state.loaded) {
            item { Text("Loading module settings…", color = Muted) }
            return@PageScaffold
        }
        item(key = "master") {
            GlassContainer(Panel, Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_section_glass, tint = Silver, size = 28.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        Text("Enable LiquidBar", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(if (active) "Module connected" else "Check module status", color = if (active) Color(0xFF91D5FF) else Color(0xFFFFC58B), fontSize = 12.sp)
                    }
                    LiquidToggle(enabled, { viewModel.onToggle(GlassToggle.ENABLED, it) }, LocalBackdrop.current)
                }
            }
        }
        item(key = "surface_heading") { SectionLabel("SYSTEM EFFECTS") }
        item(key = "back") {
            RootedMenuRow("Back gesture", "Crystal glass and refraction", R.drawable.ic_section_navigation,
                state.settings.isOn(GlassToggle.BACK_GESTURE), enabled, { viewModel.onToggle(GlassToggle.BACK_GESTURE, it) }) { onOpen(GlassPage.BACK_GESTURE) }
        }
        item(key = "crystal_switches") {
            val switchSummary = when {
                !state.status.frameworkActive -> "LSPosed service unavailable · check module scope"
                !state.status.settingsScoped -> "Enable Settings in LSPosed, then reopen Settings"
                else -> "Settings scope selected · compatible native switches"
            }
            RootedMenuRow("Liquid Glass switches", switchSummary,
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SWITCHES), enabled,
                { viewModel.onToggle(GlassToggle.SWITCHES, it) }, onOpenStatus)
        }
        item(key = "launcher") {
            RootedMenuRow("Launcher menus", "Long-press app shortcuts", R.drawable.ic_section_system_apps,
                state.settings.isOn(GlassToggle.LAUNCHER_POPUP), enabled, { viewModel.onToggle(GlassToggle.LAUNCHER_POPUP, it) }, null)
        }
        item(key = "dialogs") {
            RootedMenuRow("Installer dialogs", "Install and uninstall prompts", R.drawable.ic_section_dialogs,
                state.settings.isOn(GlassToggle.INSTALLER_DIALOGS), enabled, { viewModel.onToggle(GlassToggle.INSTALLER_DIALOGS, it) }) { onOpen(GlassPage.INSTALLER_DIALOGS) }
        }
        item(key = "engine_heading") { SectionLabel("PERFORMANCE & SUPPORT") }
        item(key = "optimizer") { RootedMenuRow("Liquid Glass Optimizer", "Frame pacing, battery and thermal", R.drawable.ic_section_frame_rate, onOpen = { onOpen(GlassPage.PERFORMANCE) }) }
        item(key = "status") { RootedMenuRow("Diagnostics", "Module scope and hook status", R.drawable.ic_pulse, onOpen = onOpenStatus) }
        item(key = "about") { RootedMenuRow("About", "S23_Hype · Telegram", R.drawable.ic_info, onOpen = onOpenAbout) }
        item(key = "licenses") { RootedMenuRow("Open-source licenses", "Credits and source", R.drawable.ic_document, onOpen = onOpenLicenses) }
    }
}

@Composable
private fun MenuIcon(icon: Int) {
    Box(Modifier.size(40.dp).background(Color(0xFF181D26), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center) { AppIcon(icon, tint = Silver, size = 22.dp) }
}

@Composable
private fun RootedMenuRow(title: String, subtitle: String, icon: Int, checked: Boolean? = null,
    enabled: Boolean = true, onToggle: ((Boolean) -> Unit)? = null, onOpen: (() -> Unit)? = null) {
    GlassContainer(Panel, Modifier.fillMaxWidth(), enabled = enabled, exportForControls = checked != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).then(if (onOpen != null) Modifier.pressable(Role.Button, onOpen) else Modifier),
                verticalAlignment = Alignment.CenterVertically) {
                MenuIcon(icon)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                    Text(title, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
                        letterSpacing = (-.25).sp, color = Color.White)
                    Text(subtitle, fontSize = 12.sp, lineHeight = 16.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                }
                if (onOpen != null) AppIcon(R.drawable.ic_chevron, tint = Silver, size = 16.dp)
            }
            if (checked != null && onToggle != null) {
                Spacer(Modifier.width(8.dp))
                LiquidToggle(checked, onToggle, LocalBackdrop.current)
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(title, color = Color(0xFF91D5FF), style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp))
}
