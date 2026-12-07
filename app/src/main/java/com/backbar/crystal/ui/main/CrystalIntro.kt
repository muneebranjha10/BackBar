package com.backbar.crystal.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val scale by animateFloatAsState(if (entered) 1f else .88f,
        spring(dampingRatio = .76f, stiffness = 420f), label = "introScale")
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Row(Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(52.dp))
            Column {
                Text("LiquidBar", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                Text("S23_Hype", color = Color(0xFF91D5FF), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
