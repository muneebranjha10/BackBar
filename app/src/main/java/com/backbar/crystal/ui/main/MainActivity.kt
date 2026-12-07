package com.backbar.crystal.ui.main

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import com.backbar.crystal.GlassLayerApp
import com.backbar.crystal.ui.navigation.AppNavigation
import com.backbar.crystal.ui.theme.GlassLayerTheme

class MainActivity : ComponentActivity() {

    private val container by lazy { (application as GlassLayerApp).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        window.isNavigationBarContrastEnforced = false
        setContent {
            val dark = true
            LaunchedEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                window.isNavigationBarContrastEnforced = false
            }
            GlassLayerTheme(dark) {
                var intro by rememberSaveable { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    if (intro) {
                        delay(850)
                        intro = false
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    AppNavigation(container)
                    AnimatedVisibility(visible = intro, exit = fadeOut(tween(260))) {
                        CrystalIntro()
                    }
                }
            }
        }
    }
}
