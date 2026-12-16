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
import android.content.ComponentName
import android.provider.Settings
import com.backbar.crystal.data.source.CoverNotificationListener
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
import com.backbar.crystal.domain.model.GlassLevel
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
    if (presetDialog) AlertDialog(
        onDismissRequest = { presetDialog = false },
        title = { Text("Best Liquid Glass settings") },
        text = { Text("Apply the recommended crystal appearance and balanced 60 FPS profile. Enables selected glass effects, replaces global style and per-surface style overrides, and keeps your master switch and switch colour. Your PIN keypad animation setting stays unchanged.") },
        confirmButton = { TextButton(onClick = {
            presetDialog = false
            applyingPreset = true
            scope.launch {
                try {
                    val saved = viewModel.applyBestGlassPreset()
                    Toast.makeText(context, if (saved) "Recommended glass settings applied ♡" else "Could not save preset", Toast.LENGTH_SHORT).show()
                } finally { applyingPreset = false }
            }
        }) { Text("Apply preset") } },
        dismissButton = { TextButton(onClick = { presetDialog = false }) { Text("Cancel") } }
    )
    var hasPinWallpaper by remember { mutableStateOf(PinWallpaperAsset.exists(context)) }
    var access by remember { mutableStateOf(false) }
    val listenerReady by CoverNotificationListener.isConnected.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        access = runCatching { CoverNotificationListener.granted(context) }.getOrDefault(false)
        onPauseOrDispose { }
    }
    val enabled = state.settings.isOn(GlassToggle.ENABLED)
    val status = state.status
    val active = status.frameworkActive && status.systemUiScoped && !status.safeMode && !status.restartNeeded
    val connection = when {
        !status.frameworkActive -> "LSPosed service unavailable"
        !status.systemUiScoped -> "Select System UI in LSPosed"
        status.safeMode -> "System UI effects paused in safe mode"
        status.restartNeeded -> "Waiting for this build to load in System UI"
        else -> "System UI reported this build"
    }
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
                        Text(connection, color = if (active) Color(0xFF91D5FF) else Color(0xFFFFC58B), fontSize = 12.sp)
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
        item(key = "surface_heading") { SectionLabel("SYSTEM EFFECTS") }
        item(key = "back") {
            RootedMenuRow("Back gesture", "Crystal glass and refraction", R.drawable.ic_section_navigation,
                state.settings.isOn(GlassToggle.BACK_GESTURE), enabled, { viewModel.onToggle(GlassToggle.BACK_GESTURE, it) }) { onOpen(GlassPage.BACK_GESTURE) }
        }
        item(key = "ios_nav_bar") {
            RootedMenuRow("iOS navigation bar", "Original NavBar capsule · includes lock screen indicator",
                R.drawable.ic_section_navigation, state.settings.isOn(GlassToggle.IOS_NAV_BAR), enabled,
                { viewModel.onToggle(GlassToggle.IOS_NAV_BAR, it) })
        }
        if (state.settings.isOn(GlassToggle.IOS_NAV_BAR)) item(key = "ios_nav_style") {
            val style = state.settings.level(GlassLevel.NAV_BAR_STYLE).toInt().coerceIn(0, 3)
            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                Column(Modifier.padding(12.dp)) {
                    Text("Navigation bar style", color = Silver, fontSize = 16.sp)
                    val names = listOf("iOS Adaptive", "Fade", "Live Blur", "Liquid Glass")
                    for (pair in names.withIndex().chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for ((index, name) in pair) {
                                TextButton(modifier = Modifier.weight(1f), enabled = enabled,
                                    onClick = { viewModel.onLevelChange(GlassLevel.NAV_BAR_STYLE, index.toFloat()) }) {
                                    Text(if (style == index) "✓ $name" else name,
                                        color = if (style == index) Color(0xFF77B7FF) else Silver)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "face_unlock_motion") {
            RootedMenuRow("Face ID-style swipe animation", "Top Face ID glyph · native PIN fallback after up to 5 seconds",
                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.FACE_UNLOCK_MOTION), enabled,
                { viewModel.onToggle(GlassToggle.FACE_UNLOCK_MOTION, it) })
        }
        item(key = "pin_key_motion") {
            val summary = when {
                !enabled -> "Enable LiquidBar first"
                !active -> connection
                status.pinHooks == 0 -> "No compatible keypad hooks. See Diagnostics."
                status.pinHooks == null -> "Waiting for the keypad report"
                !android.animation.ValueAnimator.areAnimatorsEnabled() -> "System animations are turned off"
                !state.settings.isOn(GlassToggle.PIN_KEY_MOTION) -> "Glass keys rise, brighten on hold and spring back. Falling dots on supported PIN screens."
                !status.pinMotionEnabled -> "Waiting for System UI to apply the setting. Check Diagnostics if it stays here."
                status.pinKeypadDrawn -> "Glass keys drawn · Try tapping, holding and deleting"
                else -> "Open the phone’s PIN screen once, then return here to check the effect"
            }
            RootedMenuRow("PIN keypad animation", summary, R.drawable.ic_section_lockscreen,
                state.settings.isOn(GlassToggle.PIN_KEY_MOTION), enabled,
                { viewModel.onToggle(GlassToggle.PIN_KEY_MOTION, it) }, onOpenStatus)
        }
        item(key = "home_cover_glass") {
            RootedMenuRow("Liquid Glass slide",
                when {
                    !active -> connection
                    !status.launcherScoped -> "Select One UI Home in LSPosed and restart it"
                    status.homeSlideHooks == 0 -> "Status bar unavailable. Swipe down inside Home."
                    else -> "On Home, pull from the top left or center. Swipe up on the slide to close."
                },
                R.drawable.ic_section_navigation, state.settings.isOn(GlassToggle.HOME_COVER_GLASS), enabled,
                { viewModel.onToggle(GlassToggle.HOME_COVER_GLASS, it) })
        }
        if (state.settings.isOn(GlassToggle.HOME_COVER_GLASS)) item(key = "cover_clock_editor") {
            CoverClockEditor(state.settings,viewModel)
        }
        item(key = "ios_notification_center") {
            RootedMenuRow("iOS Notification Center",
                "Glass for Samsung’s visible cards. Choose detailed lock screen notifications in Settings.",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.IOS_NOTIFICATION_CENTER), enabled,
                { viewModel.onToggle(GlassToggle.IOS_NOTIFICATION_CENTER, it) })
        }
        if (state.settings.isOn(GlassToggle.IOS_NOTIFICATION_CENTER)) {
            item(key = "stack_notifications") {
                val summary = when {
                    !active -> connection
                    status.stackHooks == 0 -> "Lock screen stack unavailable. See Diagnostics."
                    !state.settings.isOn(GlassToggle.STACK_NOTIFICATIONS) ->
                        "Fold two or more visible lock screen cards into a stack"
                    !state.settings.isOn(GlassToggle.IOS_LOCKSCREEN_GESTURES) ->
                        "Pull up on the stack. Turn on iPhone-style lock screen gestures to swipe from the middle."
                    state.settings.isOn(GlassToggle.HOME_COVER_GLASS) && !status.launcherScoped ->
                        "Swipe up from the middle on the lock screen. Home also needs One UI Home scope."
                    state.settings.isOn(GlassToggle.HOME_COVER_GLASS) && (!access || !listenerReady) ->
                        "Swipe up from the middle on the lock screen. Only the Home slide needs notification access."
                    else -> "Swipe up from the middle to unfold two or more visible cards. Swipe down on empty space to fold."
                }
                RootedMenuRow("Stack notifications", summary,
                    R.drawable.ic_section_notifications, state.settings.isOn(GlassToggle.STACK_NOTIFICATIONS), enabled,
                    { viewModel.onToggle(GlassToggle.STACK_NOTIFICATIONS, it) })
            }
        }
        if (access || (state.settings.isOn(GlassToggle.STACK_NOTIFICATIONS) &&
                state.settings.isOn(GlassToggle.IOS_NOTIFICATION_CENTER) &&
                state.settings.isOn(GlassToggle.HOME_COVER_GLASS))) {
            item(key = "cover_notification_access") {
                RootedMenuRow(if (access) "Manage Home notification access" else "Allow notifications on Home",
                    "Optional Android notification access. The unlocked slide shares app names and public previews with One UI Home. Private messages stay hidden.",
                    R.drawable.ic_section_notifications, onOpen = {
                        val service = ComponentName(context, CoverNotificationListener::class.java)
                        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, service.flattenToString())
                        runCatching { context.startActivity(detail) }.recoverCatching {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }.onFailure {
                            Toast.makeText(context, "Open Notification access in Android Settings", Toast.LENGTH_LONG).show()
                        }
                    })
            }
        }
        item(key = "fluid_unlock") {
            RootedMenuRow("Fluid unlock animation", "Home icon fly-in after native unlock · One UI Home scope required",
                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.FLUID_UNLOCK), enabled,
                { viewModel.onToggle(GlassToggle.FLUID_UNLOCK, it) })
        }
        item(key = "ios_lockscreen_gestures") {
            RootedMenuRow("iPhone-style lock screen gestures", "Swipe up from the middle for notifications or from the bottom for Samsung unlock",
                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.IOS_LOCKSCREEN_GESTURES), enabled,
                { viewModel.onToggle(GlassToggle.IOS_LOCKSCREEN_GESTURES, it) })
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
        if (hasPinWallpaper) item(key = "pin_wallpaper_remove") {
            RootedMenuRow("Remove selected wallpaper", "Delete the previously selected local image",
                R.drawable.ic_section_lockscreen,onOpen = {
                    scope.launch {
                        withContext(Dispatchers.IO) { PinWallpaperAsset.remove(context) }
                        hasPinWallpaper=PinWallpaperAsset.exists(context)
                    }
                })
        }
        item(key = "search_bars") {
            RootedMenuRow("Liquid Glass search bars", "Settings, Settings search and One UI Home",
                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SEARCH_BARS), enabled,
                { viewModel.onToggle(GlassToggle.SEARCH_BARS, it) }, onOpenStatus)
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
