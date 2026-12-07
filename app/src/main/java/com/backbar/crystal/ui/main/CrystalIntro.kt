package com.backbar.crystal.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
    val lift by animateFloatAsState(if (entered) 0f else 42f,
        spring(dampingRatio = .70f, stiffness = 300f), label = "introLift")
    val visibility by animateFloatAsState(if (entered) 1f else 0f, tween(300), label = "introAlpha")
    Box(Modifier.fillMaxSize().background(Color(0xFF000000)), contentAlignment = Alignment.Center) {
        GlassScene(Modifier.fillMaxSize().layerBackdrop(backdrop), accent = Color(0xFF91D5FF), dim = .84f)
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer { translationY = lift.dp.toPx(); alpha = visibility }) {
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
            Text("S23_HYPE  /  LIQUID ENGINE", color = Color(0xFF91D5FF),
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
