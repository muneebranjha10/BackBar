package com.backbar.crystal.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R
import com.backbar.crystal.ui.theme.Accent
import com.backbar.crystal.ui.theme.Hairline
import com.backbar.crystal.ui.theme.OnInk

/** Compact fixed toolbar and scrollable content shared by every LiquidBar screen. */
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    pinned: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit
) {
    BackdropScreen(
        content = {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color.Black)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        if (onBack != null) GlassIconButton(R.drawable.ic_back, onBack,
                            size = 44.dp, description = stringResource(R.string.action_back))
                    }
                    Text(title, color = OnInk, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.widthIn(min = 44.dp), contentAlignment = Alignment.CenterEnd) {
                        Row { actions() }
                    }
                }
                Spacer(Modifier.height(3.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    if (pinned != null) item(key = "preview") { pinned() }
                    content()
                }
                if (bottomBar != null) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { bottomBar() }
                }
            }
        },
        overlay = overlay
    )
}
