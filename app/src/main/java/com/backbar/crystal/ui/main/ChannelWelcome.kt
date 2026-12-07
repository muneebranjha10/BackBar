package com.backbar.crystal.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R

@Composable
internal fun ChannelWelcome(onOpen: () -> Unit, onSkip: () -> Unit) {
    BackHandler { onSkip() }
    Box(Modifier.fillMaxSize().background(Color(0xFF000000)).systemBarsPadding(),
        contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(108.dp))
            Text("Welcome to LiquidBar", style = MaterialTheme.typography.headlineMedium,
                color = Color.White, textAlign = TextAlign.Center)
            Image(painterResource(R.drawable.liquidbar_telegram), "Telegram", Modifier.size(68.dp))
            Text("S23_Hype", style = MaterialTheme.typography.headlineSmall, color = Color(0xFF91D5FF))
            Text("@s23_hype", color = Color(0xFFADBBD0))
            Text("Opening our Telegram channel shortly. You can skip and continue to the app.",
                color = Color(0xFFADBBD0), textAlign = TextAlign.Center)
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF91D5FF), contentColor = Color(0xFF000000))) {
                Text("Open Telegram")
            }
            TextButton(onClick = onSkip) { Text("Skip for now", color = Color(0xFFADBBD0)) }
        }
    }
}
