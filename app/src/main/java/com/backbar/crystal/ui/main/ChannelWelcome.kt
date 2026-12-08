package com.backbar.crystal.ui.main

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import com.backbar.crystal.R

/** Two-stage, optional invitation. Confirmation is self-reported, not account verification. */
@Composable
internal fun ChannelWelcome(stage: Int, onTikTok: () -> Unit, onTelegram: () -> Unit,
                            onConfirm: () -> Unit, onSkip: () -> Unit) {
    val accent = Color(0xFFB5C8E8)
    val muted = Color(0xFFB7B9C4)
    val animate = remember { ValueAnimator.areAnimatorsEnabled() }
    val confirm = stage == 1
    val message = if (confirm)
        "A little follow means a lot to me. Thank you for supporting LiquidBar and being part of our glass journey! ♡"
    else "Hey, cutie! ♡ Welcome to LiquidBar. I share new builds, little previews and glass magic on TikTok. Would you like to support my work?"
    Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(82.dp))
    }
    Dialog(onDismissRequest = onSkip) {
        key(stage) {
            var entered by remember { mutableStateOf(!animate) }
            val scale by animateFloatAsState(if (entered) 1f else .88f,
                spring(dampingRatio = .66f, stiffness = 330f), label = "socialPopup")
            var count by remember { mutableIntStateOf(if (animate) 0 else message.length) }
            LaunchedEffect(message) {
                entered = true
                if (animate) {
                    for (n in 1..message.length) {
                        count = n
                        delay(14L)
                    }
                }
            }
            Surface(shape = RoundedCornerShape(30.dp), color = Color(0xFF191B23),
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    scaleX = if (animate) scale else 1f
                    scaleY = if (animate) scale else 1f
                }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Image(painterResource(R.drawable.liquidbar_tiktok), "TikTok", Modifier.size(58.dp))
                    Text(if (confirm) "Did you follow me? ♡" else "A little love for LiquidBar",
                        style = MaterialTheme.typography.headlineSmall, color = Color.White,
                        textAlign = TextAlign.Center)
                    Text("@S23_hype55", color = accent, style = MaterialTheme.typography.titleMedium)
                    Text(message.take(count), color = muted, textAlign = TextAlign.Center,
                        minLines = 4, modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                            contentDescription = message
                        })
                    Button(onClick = if (confirm) onConfirm else onTikTok,
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black)) {
                        Text(if (confirm) "I followed! ♡" else "Open TikTok")
                    }
                    if (confirm) {
                        TextButton(onClick = onTikTok) { Text("Visit profile again", color = accent) }
                    } else {
                        TextButton(onClick = onTelegram) { Text("Visit Telegram too", color = accent) }
                    }
                    TextButton(onClick = onSkip) { Text("Maybe later · continue", color = muted) }
                    Text("Created by S23_Hype", color = muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
