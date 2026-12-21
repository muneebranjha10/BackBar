package com.backbar.crystal.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import com.backbar.crystal.ui.theme.Surface
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.navigationGlassBackground
import io.github.neoruaa.glasmio.glass.rememberNavigationInnerShadows
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop

@Composable
fun Modifier.glass(backdrop: Backdrop, shape: Shape, tint: (() -> Color)? = null,
    frosted: Boolean = false, exported: LayerBackdrop? = null): Modifier {
    val appearance = LocalGlassAppearance.current
    val material = if (frosted) NavigationGlassMaterial.RegularMedium else NavigationGlassMaterial.Clear
    val shell = if (LocalGlassColors.current.isDark)
        border(.65.dp, Color.White.copy(alpha = .09f), shape) else this
    return shell.navigationGlassBackground(
        backdrop = backdrop, shape = { shape }, containerColor = Surface,
        navigationMaterial = true, isDark = LocalGlassColors.current.isDark,
        innerShadows = rememberNavigationInnerShadows(appearance.usesRefraction),
        material = material, blurRadius = material.frostRadius, appearance = appearance,
        exportedBackdrop = exported,
        materialTint = tint?.invoke()?.copy(alpha = .10f)
    )
}
