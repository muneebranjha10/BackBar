package com.backbar.crystal.ui.components

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

@Composable
fun BackdropScreen(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit
) {
    val background = rememberLayerBackdrop()
    val layer = rememberLayerBackdrop()
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(layer)
        ) {
            Box(Modifier.fillMaxSize().layerBackdrop(background).background(Color.Black))
            CompositionLocalProvider(LocalBackdrop provides background) {
                content()
            }
        }
        CompositionLocalProvider(LocalBackdrop provides layer) {
            overlay()
        }
    }
}
