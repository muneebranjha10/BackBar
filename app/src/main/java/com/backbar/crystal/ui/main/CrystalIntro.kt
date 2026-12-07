package com.backbar.crystal.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import com.backbar.crystal.ui.components.GlassScene
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R

@Composable
internal fun CrystalIntro() {
    val backdrop = rememberLayerBackdrop()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val scale by animateFloatAsState(if (entered) 1f else .64f,
        spring(dampingRatio = .69f, stiffness = 330f), label = "liquidMark")
    Box(Modifier.fillMaxSize().background(Color(0xFF080C0A)), contentAlignment = Alignment.Center) {
        GlassScene(Modifier.fillMaxSize().layerBackdrop(backdrop), accent = Color(0xFFAEF5CD), dim = .84f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(150.dp).graphicsLayer {
                scaleX = scale; scaleY = scale
            }.drawBackdrop(
                backdrop = backdrop, shape = { CircleShape },
                effects = { lens(10.dp.toPx(), 16.dp.toPx(), chromaticAberration = true) },
                highlight = { Highlight.Default },
                onDrawSurface = { drawRect(Color.White.copy(alpha = .025f)) }
            ), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(144.dp))
            }
            Text("LiquidBar", color = Color.White, style = MaterialTheme.typography.headlineLarge)
            Text("S23_HYPE  /  LIQUID ENGINE", color = Color(0xFFAEF5CD),
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
