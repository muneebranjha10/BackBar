package com.backbar.crystal.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.ui.components.AppIcon
import com.backbar.crystal.ui.components.GlassContainer
import com.backbar.crystal.ui.components.LocalBackdrop
import com.backbar.crystal.ui.components.PageScaffold
import com.backbar.crystal.ui.components.pressable
import com.backbar.crystal.ui.components.liquid.LiquidToggle
import com.backbar.crystal.ui.theme.Accent
import com.backbar.crystal.ui.theme.OnInk
import com.backbar.crystal.ui.theme.OnInkMuted

private val Shell = RoundedCornerShape(26.dp)
private val Ice = Color(0xFF91D5FF)
private val Violet = Color(0xFFB6A2FF)
private val Aqua = Color(0xFF6EE7F5)
private val Rose = Color(0xFFF2A9D6)
private val Gold = Color(0xFFFFC58B)

private data class SurfaceTile(val title: String, val detail: String, val icon: Int,
    val color: Color, val toggle: GlassToggle, val page: GlassPage?)

private val tiles = listOf(
    SurfaceTile("Back gesture", "Crystal lens", R.drawable.ic_section_navigation, Ice, GlassToggle.BACK_GESTURE, GlassPage.BACK_GESTURE),
    SurfaceTile("Notifications", "Card refraction", R.drawable.ic_section_notifications, Violet, GlassToggle.NOTIFICATIONS, GlassPage.NOTIFICATIONS),
    SurfaceTile("Shade", "Panel material", R.drawable.ic_section_quick_settings, Aqua, GlassToggle.SHADE_BACKGROUND, GlassPage.BACKGROUND),
    SurfaceTile("Launcher", "App shortcuts", R.drawable.ic_section_system_apps, Rose, GlassToggle.LAUNCHER_POPUP, null),
    SurfaceTile("Dialogs", "Installer glass", R.drawable.ic_section_dialogs, Gold, GlassToggle.INSTALLER_DIALOGS, GlassPage.INSTALLER_DIALOGS)
)

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpen: (GlassPage) -> Unit,
    onOpenStatus: () -> Unit, onOpenAbout: () -> Unit, onOpenLicenses: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) { viewModel.onResume(); onPauseOrDispose { } }
    val enabled = state.settings.isOn(GlassToggle.ENABLED)
    val active = state.status.frameworkActive && !state.status.safeMode
    val count = tiles.count { state.settings.isOn(it.toggle) }
    val profile = stringResource(modeTitle(state.settings.performance))
    val halo by animateFloatAsState(if (enabled) 1f else .82f,
        spring(dampingRatio = .65f, stiffness = 260f), label = "engineHalo")

    PageScaffold(title = "LiquidBar", bottomBar = {
        GlassContainer(RoundedCornerShape(32.dp), Modifier.fillMaxWidth(),
            tint = { Color(0xFF0C1423).copy(alpha = .86f) }) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                DockItem("Tune", R.drawable.ic_section_frame_rate, Ice, Modifier.weight(1f)) { onOpen(GlassPage.PERFORMANCE) }
                DockItem("Status", R.drawable.ic_pulse, if (active) Aqua else Gold, Modifier.weight(1f), onOpenStatus)
                DockItem("About", R.drawable.ic_person, Violet, Modifier.weight(1f), onOpenAbout)
            }
        }
    }) {
        item(key = "engine") {
            GlassContainer(Shell, Modifier.fillMaxWidth(), tint = { Color(0xFF091221).copy(alpha = .72f) }) {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("LIQUID ENGINE", color = Ice, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        Text(if (active) "CONNECTED" else "CHECK STATUS", color = if (active) Aqua else Gold,
                            style = MaterialTheme.typography.labelSmall, modifier = Modifier.pressable(Role.Button, onOpenStatus).padding(4.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(142.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(140.dp).graphicsLayer { scaleX = halo; scaleY = halo }
                            .background(Brush.radialGradient(listOf(Color(0x553A8DFF), Color.Transparent)), CircleShape))
                        Box(Modifier.size(110.dp).graphicsLayer { scaleX = halo; scaleY = halo }
                            .border(1.dp, Brush.sweepGradient(listOf(Violet, Color.Transparent, Ice, Aqua, Violet)), CircleShape)
                            .background(Brush.radialGradient(listOf(Color(0xFF132C4C), Color(0xFF070D17))), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(98.dp))
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (enabled) "Crystal mode" else "Engine paused", color = OnInk, style = MaterialTheme.typography.headlineMedium)
                            Text(if (enabled) "$count of 5 effects selected" else "Enable to apply effects", color = OnInkMuted,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.loaded) LiquidToggle(enabled, { viewModel.onToggle(GlassToggle.ENABLED, it) }, LocalBackdrop.current)
                    }
                    Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .45f), RoundedCornerShape(16.dp))
                        .pressable(Role.Button) { onOpen(GlassPage.PERFORMANCE) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(R.drawable.ic_section_frame_rate, tint = Ice)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text("Adaptive optimizer", color = OnInk, style = MaterialTheme.typography.titleSmall)
                            Text("Profile · $profile", color = OnInkMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        AppIcon(R.drawable.ic_chevron, tint = Ice, size = 16.dp)
                    }
                }
            }
        }
        if (state.status.restartNeeded || state.status.safeMode) {
            item(key = "restart") { RestartBanner(state.restart, state.status.safeMode, viewModel::onRestart) }
        }
        if (!state.loaded) {
            item { Text("Loading module settings…", color = OnInkMuted) }
            return@PageScaffold
        }
        item(key = "label") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Surfaces", style = MaterialTheme.typography.headlineSmall, color = OnInk, modifier = Modifier.weight(1f))
                Text("CUSTOMIZE", color = Accent, style = MaterialTheme.typography.labelSmall)
            }
        }
        items(3, key = { "surface-$it" }) { index ->
            val pair = tiles.drop(index * 2).take(2)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 320.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { tile ->
                            SurfaceCard(tile, state.settings.isOn(tile.toggle), enabled, Modifier.fillMaxWidth(),
                                { viewModel.onToggle(tile.toggle, it) }, tile.page?.let { page -> { onOpen(page) } })
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { tile ->
                            SurfaceCard(tile, state.settings.isOn(tile.toggle), enabled, Modifier.weight(1f),
                                { viewModel.onToggle(tile.toggle, it) }, tile.page?.let { page -> { onOpen(page) } })
                        }
                        if (pair.size == 1) {
                            GlassContainer(Shell, Modifier.weight(1f)) {
                                Column(Modifier.fillMaxWidth().heightIn(min = 142.dp).pressable(Role.Button, onOpenLicenses)
                                    .padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppIcon(R.drawable.ic_document, tint = Ice, size = 27.dp)
                                    Text("Open source", color = OnInk, style = MaterialTheme.typography.titleMedium)
                                    Text("Credits & licenses", color = OnInkMuted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "licenses_access") {
            Text("Open-source licenses", color = OnInkMuted, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.fillMaxWidth().pressable(Role.Button, onOpenLicenses).padding(8.dp))
        }
    }
}

@Composable
private fun SurfaceCard(tile: SurfaceTile, checked: Boolean, enabled: Boolean, modifier: Modifier,
    onToggle: (Boolean) -> Unit, onOpen: (() -> Unit)?) {
    val tint by androidx.compose.animation.animateColorAsState(
        if (checked && enabled) tile.color.copy(alpha = .115f) else Color.White.copy(alpha = .045f),
        label = "surfaceTint")
    GlassContainer(Shell, modifier, tint = { tint }, enabled = enabled) {
        Column(Modifier.fillMaxWidth().heightIn(min = 142.dp).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.pressable(Role.Button, onOpen) else Modifier),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(tile.color.copy(alpha = .12f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center) { AppIcon(tile.icon, tint = tile.color, size = 23.dp) }
                Spacer(Modifier.weight(1f))
                if (onOpen != null) AppIcon(R.drawable.ic_chevron, tint = tile.color, size = 16.dp)
            }
            Column(Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.pressable(Role.Button, onOpen) else Modifier)) {
                Text(tile.title, color = OnInk, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tile.detail, color = OnInkMuted, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (checked) "ON" else "OFF", color = if (checked) tile.color else OnInkMuted,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                LiquidToggle(checked, onToggle, LocalBackdrop.current)
            }
        }
    }
}

@Composable
private fun DockItem(label: String, icon: Int, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.pressable(Role.Button, onClick).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AppIcon(icon, tint = color, size = 22.dp)
        Text(label, color = color, style = MaterialTheme.typography.labelSmall)
    }
}
