package com.backbar.crystal.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.ui.components.GlassContainer
import com.backbar.crystal.ui.components.PageScaffold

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
    val issue = state.status.issueColor()
    var menuOpen by remember { mutableStateOf(false) }
    val dim by animateFloatAsState(if (enabled) 1f else DIMMED_ALPHA, tween(DIM_MS), label = "masterDim")
    val dimmed = Modifier
        .fillMaxWidth()
        .graphicsLayer { alpha = dim }

    PageScaffold(
        title = stringResource(R.string.app_name),
        overlay = {
            HomeMenu(
                visible = menuOpen,
                issue = issue,
                onStatus = onOpenStatus,
                onAbout = onOpenAbout,
                onLicenses = onOpenLicenses,
                onDismiss = { menuOpen = false }
            )
        },
        actions = {
            MenuButton(issue, onClick = { menuOpen = true })
        }
    ) {
        if (state.status.restartNeeded || state.status.safeMode) {
            item(key = "restart") { RestartBanner(state.restart, state.status.safeMode, viewModel::onRestart, Modifier.animateItem()) }
        }
        if (!state.loaded) return@PageScaffold
        item(key = "master") {
            MasterCard(enabled) { viewModel.onToggle(GlassToggle.ENABLED, it) }
        }
        item(key = "optimizer") {
            GlassContainer(CardShape, Modifier.fillMaxWidth().animateItem()) {
                ChoiceRow(
                    stringResource(R.string.optimizer_title),
                    stringResource(modeTitle(state.settings.performance)) + " · " +
                        stringResource(R.string.optimizer_subtitle)
                ) { onOpen(GlassPage.PERFORMANCE) }
            }
        }
        item(key = "backbar") {
            GlassContainer(CardShape, dimmed.animateItem(), enabled = enabled) {
                val page = GlassPage.BACK_GESTURE
                SplitToggleRow(
                    stringResource(page.title),
                    stringResource(page.summary),
                    state.settings.isOn(GlassToggle.BACK_GESTURE),
                    { viewModel.onToggle(GlassToggle.BACK_GESTURE, it) }
                ) { onOpen(page) }
            }
        }
        item(key = "notifications") {
            GlassContainer(CardShape, dimmed.animateItem(), enabled = enabled) {
                val page = GlassPage.NOTIFICATIONS
                SplitToggleRow(
                    stringResource(page.title),
                    stringResource(page.summary),
                    state.settings.isOn(GlassToggle.NOTIFICATIONS),
                    { viewModel.onToggle(GlassToggle.NOTIFICATIONS, it) }
                ) { onOpen(page) }
            }
        }
        item(key = "shade_background") {
            GlassContainer(CardShape, dimmed.animateItem(), enabled = enabled) {
                val page = GlassPage.BACKGROUND
                SplitToggleRow(
                    stringResource(page.title),
                    stringResource(page.summary),
                    state.settings.isOn(GlassToggle.SHADE_BACKGROUND),
                    { viewModel.onToggle(GlassToggle.SHADE_BACKGROUND, it) }
                ) { onOpen(page) }
            }
        }
        item(key = "installer_dialog") {
            GlassContainer(CardShape, dimmed.animateItem(), enabled = enabled) {
                val page = GlassPage.INSTALLER_DIALOGS
                SplitToggleRow(
                    stringResource(page.title),
                    stringResource(page.summary),
                    state.settings.isOn(GlassToggle.INSTALLER_DIALOGS),
                    { viewModel.onToggle(GlassToggle.INSTALLER_DIALOGS, it) }
                ) { onOpen(page) }
            }
        }
        item(key = "launcher_popup") {
            GlassContainer(CardShape, dimmed.animateItem(), enabled = enabled) {
                ToggleRow(
                    stringResource(R.string.launcher_popup_title),
                    stringResource(R.string.launcher_popup_summary),
                    state.settings.isOn(GlassToggle.LAUNCHER_POPUP)
                ) { viewModel.onToggle(GlassToggle.LAUNCHER_POPUP, it) }
            }
        }
    }
}

private const val DIM_MS = 300
