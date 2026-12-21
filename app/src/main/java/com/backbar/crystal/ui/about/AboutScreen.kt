package com.backbar.crystal.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R
import com.backbar.crystal.ui.components.GlassContainer
import com.backbar.crystal.ui.components.PageScaffold
import com.backbar.crystal.ui.components.openUrl
import com.backbar.crystal.ui.components.pressable
import com.backbar.crystal.ui.theme.Accent
import com.backbar.crystal.ui.theme.OnInk
import com.backbar.crystal.ui.theme.OnInkMuted

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    PageScaffold("About", onBack) { aboutItems(context) }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.aboutItems(context: android.content.Context) {
        item(key = "creator") {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.liquidbar_mark), null, Modifier.size(56.dp))
                Text("LiquidBar", color = OnInk, style = MaterialTheme.typography.headlineLarge)
                Text("Created by", color = OnInkMuted, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp))
                Text("S23_Hype", color = Accent, style = MaterialTheme.typography.headlineMedium)
                Text("Early Public Beta", color = androidx.compose.ui.graphics.Color(0xFFFFC58B),
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            }
        }
        item(key = "public_beta_notice") { com.backbar.crystal.ui.components.PublicBetaNotice() }
        item(key = "animation_credits") {
            GlassContainer(RoundedCornerShape(18.dp), Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Credits", color = Accent, style = MaterialTheme.typography.titleMedium)
                    Text("Face ID source code by Orvex", color = OnInk,
                        style = MaterialTheme.typography.bodyLarge)
                    Text("Glass controls and optics · Glasmio 0.1.7 by NEORUAA", color = OnInk,
                        style = MaterialTheme.typography.bodyLarge)
                    Text("iOS unlock animation by Alireza", color = OnInk,
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item(key = "telegram") {
            GlassContainer(RoundedCornerShape(18.dp), Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().pressable(Role.Button) {
                    openUrl(context, "https://t.me/s23_hype")
                }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.liquidbar_telegram), "Telegram", Modifier.size(48.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("S23_Hype", color = OnInk, style = MaterialTheme.typography.titleMedium)
                        Text("@s23_hype · Telegram channel", color = OnInkMuted,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("↗", color = Accent, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        item(key = "tiktok") {
            GlassContainer(RoundedCornerShape(18.dp), Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().pressable(Role.Button) {
                    openUrl(context, "https://www.tiktok.com/@S23_hype55")
                }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.liquidbar_tiktok), "TikTok", Modifier.size(48.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text("S23_Hype", color = OnInk, style = MaterialTheme.typography.titleMedium)
                        Text("@S23_hype55 · TikTok", color = OnInkMuted,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("↗", color = Accent, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        item(key = "source_credit") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Based on GlassLayer by Mahmud0808 / DrDisagree · GPLv3 · No warranty",
                    color = OnInkMuted, style = MaterialTheme.typography.bodySmall)
                Text("Source code and notices", color = Accent,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.pressable(Role.Button) {
                        openUrl(context, "https://github.com/muneebranjha10/BackBar")
                    }.padding(8.dp))
            }
        }
}
