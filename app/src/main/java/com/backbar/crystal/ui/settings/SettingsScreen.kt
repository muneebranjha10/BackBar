package com.backbar.crystal.ui.settings

import androidx.compose.foundation.Image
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
import com.backbar.crystal.BuildConfig
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.ui.components.*
import com.backbar.crystal.ui.components.liquid.LiquidToggle

private val Panel = RoundedCornerShape(24.dp)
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
        item(key = "hero") {
            GlassContainer(RoundedCornerShape(32.dp), Modifier.fillMaxWidth(), tint = { Color(0xFF222630) }) {
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    RootedStyleHero(Modifier.fillMaxWidth().height(164.dp))
                    Text("LiquidBar", fontSize = 34.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-1.2).sp, color = Color.White)
                    Text("Make it yours", fontSize = 15.sp, color = Color(0xFFC7C7D0), modifier = Modifier.padding(top = 6.dp))
                    GlassContainer(RoundedCornerShape(20.dp), Modifier.padding(top = 14.dp).widthIn(max = 245.dp)) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                            Text("${BuildConfig.VERSION_NAME}  ·  s23_hype", color = Color(0xFFB5C8E8), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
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
                    MenuIcon(R.drawable.ic_section_glass)
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        Text("Enable LiquidBar", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(if (active) "Module connected" else "Check module status", color = Muted, fontSize = 12.sp)
                    }
                    LiquidToggle(enabled, { viewModel.onToggle(GlassToggle.ENABLED, it) }, LocalBackdrop.current)
                }
            }
        }
        item(key = "back") {
            RootedMenuRow("Back gesture", "Crystal glass and refraction", R.drawable.ic_section_navigation,
                state.settings.isOn(GlassToggle.BACK_GESTURE), enabled, { viewModel.onToggle(GlassToggle.BACK_GESTURE, it) }) { onOpen(GlassPage.BACK_GESTURE) }
        }
        item(key = "notifications") {
            RootedMenuRow("Notification cards", "Glass cards and heads-up banners", R.drawable.ic_section_notifications,
                state.settings.isOn(GlassToggle.NOTIFICATIONS), enabled, { viewModel.onToggle(GlassToggle.NOTIFICATIONS, it) }) { onOpen(GlassPage.NOTIFICATIONS) }
        }
        item(key = "shade") {
            RootedMenuRow("Notification shade", "Transparency and blur", R.drawable.ic_section_quick_settings,
                state.settings.isOn(GlassToggle.SHADE_BACKGROUND), enabled, { viewModel.onToggle(GlassToggle.SHADE_BACKGROUND, it) }) { onOpen(GlassPage.BACKGROUND) }
        }
        item(key = "launcher") {
            RootedMenuRow("Launcher menus", "Long-press app shortcuts", R.drawable.ic_section_system_apps,
                state.settings.isOn(GlassToggle.LAUNCHER_POPUP), enabled, { viewModel.onToggle(GlassToggle.LAUNCHER_POPUP, it) }, null)
        }
        item(key = "dialogs") {
            RootedMenuRow("Installer dialogs", "Install and uninstall prompts", R.drawable.ic_section_dialogs,
                state.settings.isOn(GlassToggle.INSTALLER_DIALOGS), enabled, { viewModel.onToggle(GlassToggle.INSTALLER_DIALOGS, it) }) { onOpen(GlassPage.INSTALLER_DIALOGS) }
        }
        item(key = "optimizer") { RootedMenuRow("Liquid Glass Optimizer", "Frame pacing, battery and thermal", R.drawable.ic_section_frame_rate, onOpen = { onOpen(GlassPage.PERFORMANCE) }) }
        item(key = "status") { RootedMenuRow("Diagnostics", "Module scope and hook status", R.drawable.ic_pulse, onOpen = onOpenStatus) }
        item(key = "about") { RootedMenuRow("About", "S23_Hype · Telegram", R.drawable.ic_info, onOpen = onOpenAbout) }
        item(key = "licenses") { RootedMenuRow("Open-source licenses", "Credits and source", R.drawable.ic_document, onOpen = onOpenLicenses) }
    }
}

@Composable
private fun MenuIcon(icon: Int) {
    GlassContainer(RoundedCornerShape(16.dp), Modifier.size(48.dp), tint = { Color(0xFF222630) }) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { AppIcon(icon, tint = Silver, size = 24.dp) }
    }
}

@Composable
private fun RootedMenuRow(title: String, subtitle: String, icon: Int, checked: Boolean? = null,
    enabled: Boolean = true, onToggle: ((Boolean) -> Unit)? = null, onOpen: (() -> Unit)? = null) {
    GlassContainer(Panel, Modifier.fillMaxWidth(), enabled = enabled) {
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
