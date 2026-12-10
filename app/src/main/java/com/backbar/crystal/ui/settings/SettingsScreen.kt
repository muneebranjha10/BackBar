package com.backbar.crystal.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.backbar.crystal.data.source.PinWallpaperAsset
import com.backbar.crystal.ui.display.GlassAppearanceActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.GlassPreset
import androidx.compose.material3.RadioButton
import com.backbar.crystal.ui.components.*
import com.backbar.crystal.ui.components.liquid.LiquidToggle
import com.backbar.crystal.ui.components.liquid.ToggleSpec

private val Panel = RoundedCornerShape(20.dp)
private val Silver = Color(0xFFD5E0F7)
private val Muted = Color(0xFFA6A8B1)

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpen: (GlassPage) -> Unit,
    onOpenStatus: () -> Unit, onOpenAbout: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var presetDialog by remember { mutableStateOf(false) }
    var applyingPreset by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(GlassPreset.CRYSTAL) }
    if (presetDialog) AlertDialog(
        onDismissRequest = { presetDialog = false },
        title = { Text("Best Liquid Glass settings") },
        text = {
            Column {
                Text("Choose a material. Applies the balanced 60 FPS profile and replaces style overrides. Use Enable all 3.0 effects to activate preview controls. PIN stays off.")
                GlassPreset.entries.forEach { preset ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedPreset == preset, onClick = { selectedPreset = preset })
                        Text(preset.label, Modifier.pressable(Role.RadioButton) { selectedPreset = preset })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            presetDialog = false
            applyingPreset = true
            scope.launch {
                try {
                    val saved = viewModel.applyBestGlassPreset(selectedPreset)
                    Toast.makeText(context, if (saved) "Recommended glass settings applied ♡" else "Could not save preset", Toast.LENGTH_SHORT).show()
                } finally { applyingPreset = false }
            }
        }) { Text("Apply preset") } },
        dismissButton = { TextButton(onClick = { presetDialog = false }) { Text("Cancel") } }
    )
    var hasPinWallpaper by remember { mutableStateOf(PinWallpaperAsset.exists(context)) }
    LifecycleResumeEffect(viewModel) { viewModel.onResume(); onPauseOrDispose { } }
    val enabled = state.settings.isOn(GlassToggle.ENABLED)
    val active = state.status.frameworkActive && !state.status.safeMode
    PageScaffold(title = "LiquidBar") {
        item(key = "public_beta_notice") { com.backbar.crystal.ui.components.PublicBetaNotice() }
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
        item(key = "best_glass") {
            RootedMenuRow("Best Liquid Glass settings",
                if (applyingPreset) "Applying…" else "Recommended crystal look · balanced performance",
                R.drawable.ic_section_glass, onOpen = { if (!applyingPreset) presetDialog = true })
        }
        item(key = "global_appearance") {
            RootedMenuRow("Liquid Glass appearance", "Clear to Tinted · all supported effects",
                R.drawable.ic_section_glass, onOpen = {
                    context.startActivity(Intent(context, GlassAppearanceActivity::class.java))
                })
        }
        item(key = "activate_preview") {
            val preview = listOf(GlassToggle.QS_JELLY_SLIDERS, GlassToggle.QS_CRYSTAL_TILES,
                GlassToggle.CLIPBOARD_CRYSTAL, GlassToggle.RECENTS_BLUR, GlassToggle.LAUNCHER_INDICATOR)
            RootedMenuRow("Enable all 3.0 effects",
                "Experimental · ${preview.count { state.settings.isOn(it) }}/5 enabled · reopen SystemUI and One UI Home",
                R.drawable.ic_section_glass, onOpen = {
                    if(state.status.safeMode) {
                        Toast.makeText(context,"Exit module safe mode first",Toast.LENGTH_LONG).show()
                    } else {
                        viewModel.enablePreviewEffects()
                        Toast.makeText(context,"Preview settings requested. Restart SystemUI and One UI Home.",Toast.LENGTH_LONG).show()
                    }
                })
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
        item(key = "qs_jelly_preview") {
            RootedMenuRow("Jelly Quick Panel sliders", "Experimental · Samsung brightness and volume",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.QS_JELLY_SLIDERS), enabled,
                { viewModel.onToggle(GlassToggle.QS_JELLY_SLIDERS, it) })
        }
        item(key = "qs_tiles_preview") {
            RootedMenuRow("Crystal Quick Panel tiles", "Experimental · native tile edge reflections",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.QS_CRYSTAL_TILES), enabled,
                { viewModel.onToggle(GlassToggle.QS_CRYSTAL_TILES, it) })
        }
        item(key = "clipboard_preview") {
            RootedMenuRow("Clipboard Liquid Glass", "Experimental · SystemUI action chips only",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.CLIPBOARD_CRYSTAL), enabled,
                { viewModel.onToggle(GlassToggle.CLIPBOARD_CRYSTAL, it) })
        }
        item(key = "switch_color") {
            val green = state.settings.isOn(GlassToggle.SWITCH_COLOR_GREEN)
            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                Column(Modifier.fillMaxWidth().padding(13.dp)) {
                    Text("Switch ON colour", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Text("Applies to LiquidBar and compatible glass switches", color = Muted, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SwitchColorChoice("Blue", Color(ToggleSpec.BLUE_ON), !green, Modifier.weight(1f)) {
                            viewModel.onToggle(GlassToggle.SWITCH_COLOR_GREEN, false)
                        }
                        SwitchColorChoice("Green", Color(ToggleSpec.GREEN_ON), green, Modifier.weight(1f)) {
                            viewModel.onToggle(GlassToggle.SWITCH_COLOR_GREEN, true)
                        }
                    }
                }
            }
        }
        item(key = "switch_single_tap") {
            RootedMenuRow("Single-tap activation", "Tap once to toggle; dragging still works",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SWITCH_SINGLE_TAP),
                onToggle = { viewModel.onToggle(GlassToggle.SWITCH_SINGLE_TAP, it) })
        }
        item(key = "pin_beta_note") {
            GlassContainer(Panel, Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(15.dp)) {
                    Text("PIN keypad effect postponed", color = Silver, fontSize = 15.sp)
                    Text("Samsung's original keypad is used in this public beta. Experimental glass and bounce are disabled for stability.",
                        color = Muted, fontSize = 12.sp)
                }
            }
        }
        if (hasPinWallpaper) item(key = "pin_wallpaper_remove") {
            RootedMenuRow("Remove selected wallpaper", "Delete the previously selected local image",
                R.drawable.ic_section_lockscreen,onOpen = {
                    scope.launch {
                        withContext(Dispatchers.IO) { PinWallpaperAsset.remove(context) }
                        hasPinWallpaper=PinWallpaperAsset.exists(context)
                    }
                })
        }
        item(key = "crystal_lock_cards") {
            RootedMenuRow("Crystal lock screen cards", "Transparent notification glass · lock screen only",
                R.drawable.ic_section_notifications, state.settings.isOn(GlassToggle.CRYSTAL_LOCKSCREEN_CARDS), enabled,
                { viewModel.onToggle(GlassToggle.CRYSTAL_LOCKSCREEN_CARDS, it) })
        }
        item(key = "original_shade") {
            RootedMenuRow("Notification panel", "Original GlassLayer · native blur and transparency",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SHADE_BACKGROUND), enabled,
                { viewModel.onToggle(GlassToggle.SHADE_BACKGROUND, it) }) { onOpen(GlassPage.BACKGROUND) }
        }
        item(key = "search_bars") {
            RootedMenuRow("Liquid Glass search bars", "Settings, Settings search and One UI Home",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SEARCH_BARS), enabled,
                { viewModel.onToggle(GlassToggle.SEARCH_BARS, it) }, onOpenStatus)
        }
        item(key = "recents_blur_preview") {
            RootedMenuRow("Recent apps blur", "Experimental · enhanced native transition blur",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.RECENTS_BLUR), enabled,
                { viewModel.onToggle(GlassToggle.RECENTS_BLUR, it) })
        }
        item(key = "indicator_preview") {
            RootedMenuRow("Liquid page indicator", "Experimental · elastic active pill; native dots retained",
                R.drawable.ic_section_navigation, state.settings.isOn(GlassToggle.LAUNCHER_INDICATOR), enabled,
                { viewModel.onToggle(GlassToggle.LAUNCHER_INDICATOR, it) })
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

@Composable
private fun SwitchColorChoice(label: String, color: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.background(if (selected) Color(0xFF293342) else Color(0xFF181D26),
        RoundedCornerShape(13.dp)).pressable(Role.RadioButton, onClick).padding(horizontal = 10.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(18.dp).background(color, RoundedCornerShape(9.dp)))
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (selected) Text("✓", color = Silver, fontSize = 14.sp)
    }
}
