package com.backbar.crystal.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R
import com.backbar.crystal.ui.components.GlassScene
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight

@Composable
internal fun CrystalIntro() {
    val backdrop = rememberLayerBackdrop()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val scale by animateFloatAsState(if (entered) 1f else .72f,
        spring(dampingRatio = .64f, stiffness = 320f), label = "crystalIntro")
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures {} },
        contentAlignment = Alignment.Center) {
        GlassScene(Modifier.fillMaxSize().layerBackdrop(backdrop),
            accent = Color(0xFF8CE4FF), dim = .70f, orbScale = .85f)
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            Box(Modifier.size(116.dp).drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = { lens(12.dp.toPx(), 20.dp.toPx(), chromaticAberration = true) },
                highlight = { Highlight.Default },
                onDrawSurface = { drawRect(Color.White.copy(alpha = .05f)) }
            ), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.backbar_crystal_mark), null, Modifier.size(112.dp))
            }
            Text("BackBar", color = Color.White, style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(top = 20.dp))
            Text("Created by S23_Hype", color = Color(0xFF8CE4FF),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
