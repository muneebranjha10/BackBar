package com.backbar.crystal.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R
import com.backbar.crystal.ui.components.GlassContainer
import com.backbar.crystal.ui.components.PageScaffold
import com.backbar.crystal.ui.components.openUrl
import com.backbar.crystal.ui.components.pressable
import com.backbar.crystal.ui.theme.Accent
import com.backbar.crystal.ui.theme.OnInk

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    PageScaffold(stringResource(R.string.about_title), onBack) {
        item(key = "creator") {
            GlassContainer(RoundedCornerShape(28.dp), Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(painterResource(R.drawable.backbar_crystal_mark), null, Modifier.size(92.dp))
                    Text("Created by S23_Hype", style = MaterialTheme.typography.headlineSmall,
                        color = OnInk, modifier = Modifier.padding(top = 20.dp))
                    Text("@s23_hype", style = MaterialTheme.typography.titleMedium, color = Accent,
                        modifier = Modifier.pressable(Role.Button) {
                            openUrl(context, "https://t.me/s23_hype")
                        }.padding(16.dp))
                }
            }
        }
    }
}
