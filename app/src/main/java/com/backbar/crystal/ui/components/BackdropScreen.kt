package com.backbar.crystal.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop

@Composable
fun BackdropScreen(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit
) {
    val page = rememberLayerBackdrop()
    GlasmioBackdropHost(
        modifier = modifier.fillMaxSize(),
        sampledContent = { MeshBackground(Modifier.fillMaxSize()) },
        overlayContent = { background ->
            // The page samples only the mesh. Transient menus can sample the page.
            Box(Modifier.fillMaxSize().glassBackdropSource(page)) {
                CompositionLocalProvider(LocalBackdrop provides background) { content() }
            }
            GlasmioBackdropProvider(page) {
                CompositionLocalProvider(LocalBackdrop provides page) { overlay() }
            }
        }
    )
}
