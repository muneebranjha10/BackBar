package com.backbar.crystal.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.backbar.crystal.ui.components.liquid.ToggleSpec

val LocalGlassTint = staticCompositionLocalOf { 0f }

@Composable
fun GlassLayerTheme(dark: Boolean = isSystemInDarkTheme(), greenSwitches: Boolean = false,
    glassTint: Float = 0f, content: @Composable () -> Unit) {
    val target = if (dark) DarkPalette else LightPalette
    val palette = target.copy(
        ink = animated(target.ink),
        onInk = animated(target.onInk),
        onInkMuted = animated(target.onInkMuted),
        onInkFaint = animated(target.onInkFaint),
        container = animated(target.container),
        hairline = animated(target.hairline),
        accent = animated(target.accent),
        toggleTrack = animated(target.toggleTrack),
        toggleOn = animated(Color(if (greenSwitches) ToggleSpec.GREEN_ON else ToggleSpec.BLUE_ON)),
        mesh = target.mesh.map { animated(it) }
    )
    val context = LocalContext.current
    val scheme = (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).copy(
        background = palette.ink,
        surface = palette.ink,
        onBackground = palette.onInk,
        onSurface = palette.onInk,
        primary = palette.accent,
        onPrimary = palette.ink
    )
    CompositionLocalProvider(LocalPalette provides palette, LocalGlassTint provides glassTint) {
        GlasmioTheme(isDark = dark, colorScheme = scheme, typography = Typography,
            appearance = GlassAppearance(glassDiffusion = glassTint.coerceIn(0f, 1f)), content = content)
    }
}

@Composable
private fun animated(color: Color): Color = animateColorAsState(color, tween(THEME_FADE), label = "palette").value

private const val THEME_FADE = 450
