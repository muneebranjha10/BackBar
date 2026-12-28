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
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.backbar.crystal.ui.about.aboutItems
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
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

private val Panel = RoundedCornerShape(20.dp)
private val Silver = Color(0xFFC7C7CC)
private val Muted = Color(0xFF98989F)

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpen: (GlassPage) -> Unit,
    onOpenStatus: () -> Unit, onOpenAbout: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Keep the rest of the app's original orientation policy. This screen
    // hosts the same rotating surface that decorates the compact assistant.
    androidx.compose.runtime.DisposableEffect(context) {
        val activity = generateSequence(context) {
            (it as? android.content.ContextWrapper)?.baseContext
        }.filterIsInstance<android.app.Activity>().firstOrNull()
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER
        onDispose {
            if (activity != null && previous != null && !activity.isChangingConfigurations &&
                !activity.isFinishing) activity.requestedOrientation = previous
        }
    }
    val scope = rememberCoroutineScope()
    var presetDialog by remember { mutableStateOf(false) }
    var applyingPreset by remember { mutableStateOf(false) }
    if (presetDialog) AlertDialog(
        onDismissRequest = { presetDialog = false },
        title = { Text("Recommended preset") },
        text = { Text("Apply the recommended crystal appearance and balanced 60 FPS profile. Enables selected glass effects, replaces global style and per-surface style overrides, and keeps your master switch and switch colour. Your Liquid PIN layout setting stays unchanged.") },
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
    var hasPinWallpaper by remember { mutableStateOf(false) }
    var pendingGlass by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var chooseSource by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    fun enablePending() {
        val toggle = GlassToggle.entries.firstOrNull { it.name == pendingGlass }
        pendingGlass = null
        if (toggle != null) viewModel.onToggle(toggle,true)
    }
    fun requestGlass(toggle: GlassToggle, on: Boolean) {
        if (!on || hasPinWallpaper) viewModel.onToggle(toggle,on)
        else if (!importing) {
            pendingGlass = toggle.name
            chooseSource = true
        }
    }
    val chooseGlassPhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) pendingGlass = null
        else scope.launch {
            importing = true
            val ok = withContext(Dispatchers.IO) {
                PinWallpaperAsset.importImage(context,uri).also { if (it) PinWallpaperAsset.changed(context) }
            }
            hasPinWallpaper = withContext(Dispatchers.IO) { PinWallpaperAsset.exists(context) }
            importing = false
            if (ok && hasPinWallpaper) enablePending() else pendingGlass = null
            Toast.makeText(context,if (ok) "Lock glass photo saved" else "Could not read the photo",Toast.LENGTH_SHORT).show()
        }
    }
    fun pickPhoto() {
        chooseSource = false
        runCatching { chooseGlassPhoto.launch("image/*") }.onFailure {
            pendingGlass = null
            Toast.makeText(context,"Unable to open the photo picker",Toast.LENGTH_SHORT).show()
        }
    }
    if (chooseSource) AlertDialog(
        onDismissRequest = { chooseSource = false; pendingGlass = null },
        title = { Text("Lock screen wallpaper") },
        text = { Text("Static glass requires your lock screen photo. Choose the same image and crop. LiquidBar keeps a private copy and leaves your phone wallpaper unchanged.") },
        confirmButton = { TextButton(onClick = { pickPhoto() }) { Text("Choose photo") } },
        dismissButton = { TextButton(onClick = { chooseSource = false; if (pendingGlass == GlassToggle.GLASS_CENTER.name) pendingGlass = null else enablePending() }) {
            Text(if (pendingGlass == GlassToggle.GLASS_CENTER.name) "Cancel" else "Use live wallpaper")
        } }
    )
    LifecycleResumeEffect(viewModel) {
        val checkPhoto = scope.launch {
            val available = withContext(Dispatchers.IO) { PinWallpaperAsset.exists(context) }
            if (!importing) hasPinWallpaper = available
        }
        viewModel.onResume()
        onPauseOrDispose { checkPhoto.cancel() }
    }
    val enabled = state.settings.isOn(GlassToggle.ENABLED)
    val status = state.status
    val active = status.frameworkActive && status.systemUiScoped && !status.safeMode && !status.restartNeeded
    val connection = when {
        !status.frameworkActive -> "LSPosed service unavailable"
        !status.systemUiScoped -> "Select System UI in LSPosed"
        status.safeMode -> "System UI effects paused in safe mode"
        status.restartNeeded -> "Waiting for this build to load in System UI"
        else -> "System UI connected"
    }
    StudioShell(onStatus = onOpenStatus, onAppearance = {
        context.startActivity(Intent(context, GlassAppearanceActivity::class.java))
    }) { page, jump ->
        if (!state.loaded) {
            item { Text("Loading module settings…", color = Muted) }
            return@StudioShell
        }
        if (page.tab != StudioTab.ABOUT && (state.status.restartNeeded || state.status.safeMode)) {
            item(key = "restart") { RestartBanner(state.restart, state.status.safeMode, viewModel::onRestart) }
        }
        when (page.tab) {
            StudioTab.HOME -> {
                item(key = "master") {
                    GlassContainer(RoundedCornerShape(28.dp), Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.foundation.Image(
                                    androidx.compose.ui.res.painterResource(R.drawable.liquidbar_mark),
                                    null, Modifier.size(52.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(if (enabled) "Enabled" else "Disabled", color = Color.White,
                                        fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                                    Text("LiquidBar module", fontSize = 13.sp, color = Silver)
                                }
                                LiquidToggle(enabled, { viewModel.onToggle(GlassToggle.ENABLED, it) },
                                    LocalBackdrop.current, Modifier.semantics { contentDescription = "Enable LiquidBar" })
                            }
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth().pressable(Role.Button, onOpenStatus).padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                val signal = if (active) Color(0xFF79E0BB) else Color(0xFFFFC58B)
                                Box(Modifier.size(8.dp).background(signal, RoundedCornerShape(4.dp)))
                                Text(connection, color = signal, fontSize = 13.sp,
                                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                                AppIcon(R.drawable.ic_chevron, size = 14.dp)
                            }
                        }
                    }
                }
                item(key = "groups") {
                    SectionLabel("EFFECTS")
                    Spacer(Modifier.height(8.dp))
                    GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                        EffectGroup.entries.forEachIndexed { index, entry ->
                            if (index > 0) Box(Modifier.fillMaxWidth().padding(start = 68.dp).height(1.dp)
                                .background(Color.White.copy(alpha = .08f)))
                            Row(Modifier.fillMaxWidth().pressable(Role.Button) { jump(entry) }
                                .padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                MenuIcon(entry.icon())
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(entry.title, fontSize = 17.sp, color = Color.White, fontWeight = FontWeight.Medium)
                                    Text(entry.description, fontSize = 12.sp, color = Silver)
                                }
                                Text("${entry.effects.count { state.settings.isOn(it) }}/${entry.effects.size}",
                                    color = Silver, fontSize = 13.sp)
                                AppIcon(R.drawable.ic_chevron, Modifier.padding(start = 6.dp), size = 14.dp)
                            }
                        }
                    }
                }
                item(key = "global_appearance") {
                    RootedMenuRow("Liquid Glass", "Clear to Tinted · all supported effects",
                        R.drawable.ic_section_glass, onOpen = {
                            context.startActivity(Intent(context, GlassAppearanceActivity::class.java))
                        })
                }
                item(key = "beta") {
                    Text("Test build · Back up before enabling effects. View recovery steps in About.",
                        color = Muted, fontSize = 12.sp, lineHeight = 17.sp,
                        modifier = Modifier.pressable(Role.Button, onOpenAbout).padding(10.dp))
                }
            }
            StudioTab.ABOUT -> aboutItems(context)
            StudioTab.SETTINGS -> {
                item { SectionLabel("APPEARANCE") }
                item(key = "global_appearance") {
                    RootedMenuRow("Liquid Glass", "Clear to Tinted · all supported effects",
                        R.drawable.ic_section_glass, onOpen = {
                            context.startActivity(Intent(context, GlassAppearanceActivity::class.java))
                        })
                }
                item(key = "best_glass") {
                    RootedMenuRow("Recommended preset",
                        if (applyingPreset) "Applying…" else "Recommended crystal look · balanced performance",
                        R.drawable.ic_section_glass, onOpen = { if (!applyingPreset) presetDialog = true })
                }
                item(key = "switch_color") {
                    val green = state.settings.isOn(GlassToggle.SWITCH_COLOR_GREEN)
                    GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                        Column(Modifier.fillMaxWidth().padding(13.dp)) {
                            Text("Switch colour", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                            Text("Applies to LiquidBar and compatible glass switches", color = Muted, fontSize = 12.sp)
                            GlasmioSegmentedControl(
                                items = listOf(false to "Blue", true to "Green"), selected = green,
                                onSelected = { viewModel.onToggle(GlassToggle.SWITCH_COLOR_GREEN, it) },
                                backdrop = LocalBackdrop.current, height = 38.dp,
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                            )
                        }
                    }
                }
                item(key = "switch_single_tap") {
                    RootedMenuRow("Single-tap activation", "Extra tap handling for native Samsung switches",
                        R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SWITCH_SINGLE_TAP),
                        onToggle = { viewModel.onToggle(GlassToggle.SWITCH_SINGLE_TAP, it) })
                }
                item(key = "settings_photo") {
                    val on = state.settings.isOn(GlassToggle.SETTINGS_PHOTO)
                    RootedMenuRow("Settings background",
                        if (on) "Choose a photo here or at the bottom of Samsung Settings. Include Settings in LSPosed."
                        else "Turn on to add a photo and glass cards to Samsung Settings",
                        R.drawable.ic_section_system_apps, on, enabled,
                        { viewModel.onToggle(GlassToggle.SETTINGS_PHOTO, it) },
                        if (on) ({ context.startActivity(Intent(context,
                            com.backbar.crystal.ui.display.SettingsPhotoActivity::class.java)) }) else null)
                }
                item(key = "engine_heading") { SectionLabel("PERFORMANCE & SUPPORT") }
                item(key = "optimizer") { RootedMenuRow("Liquid Glass Optimizer", "Frame pacing, battery and thermal", R.drawable.ic_section_frame_rate, onOpen = { onOpen(GlassPage.PERFORMANCE) }) }
                item(key = "status") { RootedMenuRow("Diagnostics", "Module scope and hook status", R.drawable.ic_pulse, onOpen = onOpenStatus) }
            }
            StudioTab.EFFECTS -> {
                if (!enabled) item(key = "enable") {
                    RootedMenuRow("Enable LiquidBar", "Turn on the module to use these effects.",
                        R.drawable.ic_section_glass, false, onToggle = { viewModel.onToggle(GlassToggle.ENABLED, it) })
                }
                when (page.group) {
                    EffectGroup.LOCK -> {
                        item(key = "ios_nav_bar") {
                            RootedMenuRow("iOS navigation bar", "Lock screen swipe bar · sits above three-button navigation",
                                R.drawable.ic_section_navigation, state.settings.isOn(GlassToggle.IOS_NAV_BAR), enabled,
                                { on ->
                                    if (state.settings.level(GlassLevel.NAV_BAR_STYLE).toInt() == 3)
                                        requestGlass(GlassToggle.IOS_NAV_BAR, on)
                                    else viewModel.onToggle(GlassToggle.IOS_NAV_BAR, on)
                                })
                        }
                        if (state.settings.isOn(GlassToggle.IOS_NAV_BAR)) item(key = "ios_nav_style") {
                            val style = state.settings.level(GlassLevel.NAV_BAR_STYLE).toInt().coerceIn(0, 3)
                            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                                Column(Modifier.padding(12.dp)) {
                                    GlassStyleMenu("Bar style", listOf("iOS Adaptive", "Fade", "Live Blur", "Liquid Glass"),
                                        style, enabled) {
                                            viewModel.onLevelChange(GlassLevel.NAV_BAR_STYLE, it.toFloat())
                                            if (it == 3 && !hasPinWallpaper && !importing) chooseSource = true
                                        }
                                }
                            }
                        }
                        item(key = "glass_center") {
                            RootedMenuRow("Glass Notification Center",
                                "Pull from the top left on Home or over apps. Swipe up to return. Tap here to customize.",
                                R.drawable.ic_section_notifications, state.settings.isOn(GlassToggle.GLASS_CENTER), enabled,
                                { requestGlass(GlassToggle.GLASS_CENTER, it) },
                                { context.startActivity(Intent(context, com.backbar.crystal.center.CenterSettings::class.java)) })
                        }
                        item(key = "face_unlock_motion") {
                            RootedMenuRow("Face ID-style animation", "Shows the scan animation on the lock screen clock page while Samsung Face recognition is active.",
                                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.FACE_UNLOCK_MOTION), enabled,
                                { viewModel.onToggle(GlassToggle.FACE_UNLOCK_MOTION, it) })
                        }
                        val iosPin = state.settings.level(GlassLevel.PIN_DESIGN) == 1f
                        item(key = "pin_key_motion") {
                            val summary = when {
                                !enabled -> "Enable LiquidBar first"
                                !active -> connection
                                status.pinHooks == 0 -> "No compatible keypad hooks. See Diagnostics."
                                status.pinHooks == null -> "Waiting for the keypad report"
                                !state.settings.isOn(GlassToggle.PIN_KEY_MOTION) -> "Choose ColorOS or iOS Liquid Glass for your portrait PIN screen."
                                !hasPinWallpaper && status.pinMaterial != "live" -> "Static glass needs a wallpaper photo. Supported live wallpapers connect automatically."
                                !status.pinMotionEnabled -> "Waiting for System UI to apply the setting. Check Diagnostics if it stays here."
                                status.pinMaterial == "live" -> "Live wallpaper blur and Liquid Glass active"
                                status.pinMaterial == "tinted" -> "Add your lock screen wallpaper for static glass"
                                status.pinMaterial == "highlights" -> "Waiting for your photo or a supported live wallpaper"
                                status.pinMaterial == "canvas" -> "Wallpaper refraction active · Compatibility mode"
                                status.pinLayout == "native_glass" && status.pinKeypadDrawn -> "Liquid Glass · Original key spacing and labels"
                                status.pinLayout == "label_fallback" -> "Samsung keypad restored because a number could not be drawn."
                                status.pinLayout == "unavailable" -> "Original keypad kept · Couldn’t verify all ten visible keys"
                                status.pinKeypadDrawn && !android.animation.ValueAnimator.areAnimatorsEnabled() -> "Glass active · System animations are off"
                                status.pinMaterial == "glasmio" && status.pinLayout == "reference" -> if (iosPin) "iOS Liquid Glass · Glasmio refraction active" else "ColorOS · Glasmio refraction active"
                                status.pinLayout == "font_fallback" -> "Glass layout active · System font in use"
                                status.pinLayout == "adjusted" -> "Layout adjusted to leave room for system controls"
                                status.pinLayout == "reference" && status.pinKeypadDrawn -> if (iosPin) "iOS Liquid Glass · Inter" else "ColorOS · DM Sans · Delete on the right"
                                else -> "Open the phone’s PIN screen once, then return here to check the effect"
                            }
                            RootedMenuRow("Liquid PIN layout", summary, R.drawable.ic_section_lockscreen,
                                state.settings.isOn(GlassToggle.PIN_KEY_MOTION), enabled,
                                { requestGlass(GlassToggle.PIN_KEY_MOTION, it) }, onOpenStatus)
                        }
                        if (state.settings.isOn(GlassToggle.PIN_KEY_MOTION)) item(key = "pin_design") {
                            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("PIN design", fontWeight = FontWeight.Medium, color = Color.White, fontSize = 16.sp)
                                    Spacer(Modifier.height(12.dp))
                                    PinDesignChooser(iosPin, enabled) {
                                        viewModel.onLevelChange(GlassLevel.PIN_DESIGN, if (it) 1f else 0f)
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Text(if (iosPin) "English digits and letters. Samsung handles fingerprint unlock. For live refraction, remove any lock glass photo and enable your wallpaper in LiquidBar’s LSPosed scope. Select MIUI Geometry (com.miui.miwallpaper.geometry) or Samsung (com.samsung.android.wallpaper.live), then reboot."
                                        else "DM Sans numbers, floating keys and falling dots.",
                                        color = Silver, fontSize = 13.sp)
                                }
                            }
                        }
                        val cardsOn = state.settings.isOn(GlassToggle.CRYSTAL_LOCKSCREEN_CARDS)
                        item(key = "lock_card_glass") {
                            RootedMenuRow("Liquid Glass notifications",
                                if (hasPinWallpaper) "System blur and wallpaper refraction on Samsung notification cards." else "Uses system blur where available. Add a lock screen photo for refraction.",
                                R.drawable.ic_section_notifications, cardsOn, enabled,
                                { viewModel.onToggle(GlassToggle.CRYSTAL_LOCKSCREEN_CARDS, it) })
                        }
                        if (cardsOn) item(key = "lock_deck") {
                            RootedMenuRow("Stack notifications",
                                "Swipe down on cards for Stack, then Count. Swipe up to reverse, tap the count to reopen, or pinch to change views.",
                                R.drawable.ic_section_notifications, state.settings.isOn(GlassToggle.STACK_NOTIFICATIONS), enabled,
                                { viewModel.onToggle(GlassToggle.STACK_NOTIFICATIONS, it) })
                        }
                        if (cardsOn && state.settings.isOn(GlassToggle.STACK_NOTIFICATIONS)) item(key = "deck_test") {
                            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                                Column(Modifier.padding(16.dp)) { PreviewButtons(PreviewSurface.STACK) }
                            }
                        }
                        item(key = "lock_glass_photo") {
                            RootedMenuRow(if (importing) "Saving photo…" else if (hasPinWallpaper)
                                "Change lock glass photo" else "Add lock screen wallpaper",
                                if (hasPinWallpaper) "Private copy saved. Replace it when you change your wallpaper."
                                else "Use the same image and crop as your lock screen for static refraction.",
                                R.drawable.ic_section_lockscreen, enabled = !importing,
                                onOpen = { if (!importing) { pendingGlass = null; pickPhoto() } })
                        }
                        if (hasPinWallpaper && !importing) item(key = "pin_wallpaper_remove") {
                            RootedMenuRow("Remove lock glass photo", "Turns off Glass Notification Center and pauses static glass. Supported live wallpapers can still supply lock glass.",
                                R.drawable.ic_section_lockscreen,onOpen = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { PinWallpaperAsset.remove(context); PinWallpaperAsset.changed(context) }
                                        hasPinWallpaper = withContext(Dispatchers.IO) { PinWallpaperAsset.exists(context) }
                                        if (!hasPinWallpaper && state.settings.isOn(GlassToggle.GLASS_CENTER))
                                            viewModel.onToggle(GlassToggle.GLASS_CENTER, false)
                                    }
                                })
                        }
                        item(key = "fluid_unlock") {
                            RootedMenuRow("Fluid unlock animation",
                                if (status.launcherScoped) "Dock first, then apps and widgets. Uses your current wallpaper."
                                else "Select One UI Home in LSPosed and restart the launcher.",
                                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.FLUID_UNLOCK), enabled,
                                { viewModel.onToggle(GlassToggle.FLUID_UNLOCK, it) })
                        }
                        if (enabled && state.settings.isOn(GlassToggle.FLUID_UNLOCK)) item(key = "unlock_speed") {
                            val level = GlassLevel.FLUID_UNLOCK_DURATION
                            val saved = state.settings.level(level).coerceIn(level.min, level.max)
                            var draft by remember(saved) { mutableStateOf(saved) }
                            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(levelLabel(level)), color = Color.White, fontSize = 16.sp,
                                            modifier = Modifier.weight(1f))
                                        Text("${draft.roundToInt()} ms", color = Silver, fontWeight = FontWeight.Medium)
                                    }
                                    com.backbar.crystal.ui.components.liquid.LiquidSlider(
                                        value = draft, valueRange = level.min..level.max, backdrop = LocalBackdrop.current,
                                        onValueChange = { draft = (it / 50f).roundToInt() * 50f },
                                        onValueChangeFinished = { viewModel.onLevelChange(level, draft) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Faster", color = Muted, fontSize = 13.sp)
                                        TextButton(onClick = { viewModel.onLevelReset(level) }) {
                                            Text("Reset to 650 ms", color = Silver)
                                        }
                                        Text("Slower", color = Muted, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        item(key = "ios_lockscreen_gestures") {
                            RootedMenuRow("iPhone-style lock screen gestures", "Swipe up in the middle for notifications. Enable iOS navigation bar for the bottom slider.",
                                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.IOS_LOCKSCREEN_GESTURES), enabled,
                                { viewModel.onToggle(GlassToggle.IOS_LOCKSCREEN_GESTURES, it) })
                        }
                    }
                    EffectGroup.SYSTEM -> {
                        item(key = "preview_hint") {
                            Text("Tap or slide to preview both bars, even when switched off.",
                                color = Silver, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 8.dp))
                        }
                        item(key = "phone_tabs") {
                            RootedMenuRow("Phone · Sliding tabs", "Select Phone in LSPosed. Drag the glass capsule and release to switch tabs.",
                                R.drawable.ic_section_navigation, state.settings.isOn(GlassToggle.PHONE_TABS), enabled,
                                { viewModel.onToggle(GlassToggle.PHONE_TABS, it) })
                        }
                        item(key = "phone_tabs_preview") { SamsungTabPreview(dialer = true) }
                        item(key = "clock_tabs") {
                            RootedMenuRow("Clock · Sliding tabs", "Select Clock in LSPosed. Slide between Alarm, World Clock, Stopwatch and Timer.",
                                R.drawable.ic_section_navigation, state.settings.isOn(GlassToggle.CLOCK_TABS), enabled,
                                { viewModel.onToggle(GlassToggle.CLOCK_TABS, it) })
                        }
                        item(key = "clock_tabs_preview") { SamsungTabPreview(dialer = false) }
                        item(key = "back") {
                            RootedMenuRow("Back gesture", "Choose the material for the side swipe arrow", R.drawable.ic_section_navigation,
                                state.settings.isOn(GlassToggle.BACK_GESTURE), enabled, { viewModel.onToggle(GlassToggle.BACK_GESTURE, it) }) { onOpen(GlassPage.BACK_GESTURE) }
                        }
                        if (state.settings.isOn(GlassToggle.BACK_GESTURE)) item(key = "back_bar_style") {
                            val style = state.settings.level(GlassLevel.BACK_BAR_STYLE).toInt().coerceIn(0, 1)
                            GlassContainer(Panel, Modifier.fillMaxWidth(), exportForControls = false) {
                                Column(Modifier.padding(12.dp)) {
                                    GlassStyleMenu("Back bar style", listOf("Liquid Glass", "Live Blur"),
                                        style, enabled) { viewModel.onLevelChange(GlassLevel.BACK_BAR_STYLE, it.toFloat()) }
                                }
                            }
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
                        item(key = "search_bars") {
                            RootedMenuRow("Liquid Glass search bars", "Finder input and results, One UI Home and Settings search",
                                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.SEARCH_BARS), enabled,
                                { viewModel.onToggle(GlassToggle.SEARCH_BARS, it) }, onOpenStatus)
                        }
                        item(key = "eclipse_charging") {
                            val root = androidx.compose.ui.platform.LocalView.current.rootView
                            RootedMenuRow("Eclipse charging",
                                "Plug in on the portrait lock screen. Your wallpaper stays visible. Tap to preview with sound.",
                                R.drawable.ic_section_lockscreen, state.settings.isOn(GlassToggle.CHARGING_RIPPLE), enabled,
                                { viewModel.onToggle(GlassToggle.CHARGING_RIPPLE, it) }) {
                                if (root !is android.view.ViewGroup || !com.backbar.crystal.charging.EclipseView.preview(root)) {
                                    Toast.makeText(context,"Preview requires a portrait display",Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        val bixbyGlass = state.settings.isOn(GlassToggle.BIXBY_GLASS)
                        item(key = "bixby_glass") {
                            val root = androidx.compose.ui.platform.LocalView.current.rootView
                            val note = when {
                                !status.bixbyScoped -> "Select Bixby in LSPosed, then restart Bixby. Tap here to preview."
                                !status.launcherScoped -> "Select One UI Home in LSPosed for live icon refraction. Tap to preview."
                                else -> "Up to 120 Hz in portrait and landscape. Hold the Side button for Bixby on One UI Home. The glow follows speech on supported versions. Tap for a weather demo."
                            }
                            RootedMenuRow("Siri-style Bixby Liquid Glass", note, R.drawable.ic_section_glass, bixbyGlass, enabled,
                                { viewModel.onToggle(GlassToggle.BIXBY_GLASS, it) }) {
                                if (root !is android.view.ViewGroup ||
                                    !com.backbar.crystal.assistant.BixbySurface.preview(root)) {
                                    Toast.makeText(context,"Wait for the screen to finish rotating and try again",Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        item(key = "assistant_light") {
                            val root = androidx.compose.ui.platform.LocalView.current.rootView
                            RootedMenuRow("Assistant edge light",
                                if (bixbyGlass) "Paused while Bixby Liquid Glass is on" else "Tap to preview both colors in turn. Set Side button → Long press to Digital assistant. Lights up as your assistant opens while unlocked.",
                                R.drawable.ic_section_glass, state.settings.isOn(GlassToggle.ASSISTANT_LIGHT), enabled && !bixbyGlass,
                                { viewModel.onToggle(GlassToggle.ASSISTANT_LIGHT, it) }) {
                                if (root !is android.view.ViewGroup ||
                                    !com.backbar.crystal.assistant.AssistantLightView.preview(root)) {
                                    Toast.makeText(context,"Preview unavailable on this display",Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        item(key = "launcher") {
                            RootedMenuRow("Launcher menus", "Long-press app shortcuts", R.drawable.ic_section_system_apps,
                                state.settings.isOn(GlassToggle.LAUNCHER_POPUP), enabled, { viewModel.onToggle(GlassToggle.LAUNCHER_POPUP, it) }, null)
                        }
                        item(key = "dialogs") {
                            RootedMenuRow("Installer dialogs", "Install and uninstall prompts", R.drawable.ic_section_dialogs,
                                state.settings.isOn(GlassToggle.INSTALLER_DIALOGS), enabled, { viewModel.onToggle(GlassToggle.INSTALLER_DIALOGS, it) }) { onOpen(GlassPage.INSTALLER_DIALOGS) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuIcon(icon: Int) {
    Box(Modifier.size(40.dp).background(Color(0xFF111215), RoundedCornerShape(13.dp)),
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
                    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                        color = Color.White)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 4.dp))
                }
                if (onOpen != null) AppIcon(R.drawable.ic_chevron, tint = Silver, size = 16.dp)
            }
            if (checked != null && onToggle != null) {
                Spacer(Modifier.width(8.dp))
                LiquidToggle(checked, onToggle, LocalBackdrop.current,
                    Modifier.semantics { contentDescription = title })
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(title, color = Color(0xFF91D5FF), style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp))
}
