package com.backbar.crystal.ui.main

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.GlassLayerApp
import com.backbar.crystal.ui.navigation.AppNavigation
import com.backbar.crystal.ui.theme.GlassLayerTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as GlassLayerApp).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        window.isNavigationBarContrastEnforced = false
        val welcomePrefs = getSharedPreferences("liquidbar_welcome", MODE_PRIVATE)
        setContent {
            val settingsFlow = remember { container.observeSettings() }
            val switchSettings by settingsFlow.collectAsStateWithLifecycle(initialValue = container.getDefaultSettings())
            GlassLayerTheme(dark = true,
                greenSwitches = switchSettings.isOn(GlassToggle.SWITCH_COLOR_GREEN),
                singleTap = switchSettings.isOn(GlassToggle.SWITCH_SINGLE_TAP),
                glassTint = GlobalGlassTint.fraction(switchSettings.level(GlassLevel.GLOBAL_GLASS_TINT))) {
                var intro by rememberSaveable { mutableStateOf(android.animation.ValueAnimator.areAnimatorsEnabled()) }
                var welcome by remember { mutableStateOf(!welcomePrefs.getBoolean("channel_seen", false)) }
                fun finishWelcome(open: Boolean) {
                    if (!welcome) return
                    welcomePrefs.edit().putBoolean("channel_seen", true).commit()
                    welcome = false
                    if (open) {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/s23_hype"))) }
                    }
                }
                LaunchedEffect(Unit) {
                    if (intro) { delay(350); intro = false }
                }
                LaunchedEffect(intro, welcome) {
                    if (!intro && welcome) {
                        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                            delay(2500)
                            finishWelcome(true)
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    if (welcome) ChannelWelcome(onOpen = { finishWelcome(true) }, onSkip = { finishWelcome(false) })
                    else AppNavigation(container)
                    AnimatedVisibility(visible = intro, exit = fadeOut(tween(170))) { CrystalIntro() }
                }
            }
        }
    }
}
