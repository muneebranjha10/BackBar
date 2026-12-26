package com.backbar.crystal.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backbar.crystal.R

@Composable
fun PublicBetaNotice() {
    val amber = Color(0xFFFFC58B)
    GlassContainer(RoundedCornerShape(20.dp), Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.ic_public_beta_warning), "Warning",
                modifier = Modifier.size(26.dp), colorFilter = ColorFilter.tint(amber))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("LiquidBar test · ${com.backbar.crystal.BuildConfig.VERSION_NAME}", color = amber, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("LiquidBar · Created by S23_Hype", color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.Medium)
                Text("Experimental build. Some effects may flicker, lag, or be unavailable on certain One UI versions. SystemUI instability is possible.",
                    color = Color(0xFFD4D4DC), fontSize = 13.sp, lineHeight = 18.sp)
                Text("Back up first. If you experience problems, disable LiquidBar in LSPosed and reboot. Report bugs to @s23_hype.",
                    color = Color(0xFFB4B5BF), fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}
