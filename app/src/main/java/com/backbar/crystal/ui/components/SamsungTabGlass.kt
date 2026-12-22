package com.backbar.crystal.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*

internal const val SAMSUNG_GLASS_MARGIN = 20

private val icons = GlasmioIconResolver { name ->
    when (name) {
        SfSymbol.SquareStack.systemName -> Icons.Filled.Dialpad
        SfSymbol.Clock.systemName -> Icons.Filled.Schedule
        SfSymbol.PersonFilled.systemName -> Icons.Filled.Person
        SfSymbol.ClockFilled.systemName -> Icons.Filled.Alarm
        SfSymbol.Layers.systemName -> Icons.Filled.Public
        SfSymbol.ArrowClockwise.systemName -> Icons.Filled.Timer
        SfSymbol.InfoCircle.systemName -> Icons.Filled.HourglassEmpty
        else -> MaterialGlasmioIconResolver.resolve(name)
    }
}

internal fun samsungTabItems(dialer: Boolean, label: (Int) -> String? = { null }): List<GlasmioTabItem<Int>> {
    val labels = if (dialer) listOf("Keypad","Recents","Contacts")
        else listOf("Alarm","World clock","Stopwatch","Timer")
    val symbols = if (dialer) listOf(SfSymbol.SquareStack,SfSymbol.Clock,SfSymbol.PersonFilled)
        else listOf(SfSymbol.ClockFilled,SfSymbol.Layers,SfSymbol.ArrowClockwise,SfSymbol.InfoCircle)
    return symbols.mapIndexed { i,s ->
        GlasmioTabItem(i,label(i) ?: labels[i],s)
    }
}


// Both hosts use the same icon mapping, renderer, optics and gesture callbacks.
// Only their backdrop and destination handling differ.
@Composable
internal fun SamsungTabGlass(
    items: List<GlasmioTabItem<Int>>,
    selected: Int,
    select: (Int) -> Unit,
    revision: Int = 0,
    preview: Boolean = false,
    sample: DrawScope.() -> Unit
) {
    CompositionLocalProvider(LocalGlasmioIconResolver provides icons) {
        GlasmioTheme(appearance = io.github.neoruaa.glasmio.core.GlassAppearance(glassDiffusion = .12f)) {
            val background = LocalGlassColors.current.groupedBackground
            GlasmioBackdropHost(
                modifier = Modifier.fillMaxSize(),
                sampledContentClipped = true,
                sampledContent = { source ->
                    Box(Modifier.fillMaxSize().drawWithContent {
                        if (preview || drawContext.graphicsLayer === source.graphicsLayer) {
                            drawRect(background.copy(alpha = .42f))
                            sample()
                        }
                    })
                },
                overlayContent = { source ->
                    Box(Modifier.fillMaxSize().padding(horizontal = if (preview) 12.dp else SAMSUNG_GLASS_MARGIN.dp),
                        contentAlignment = androidx.compose.ui.Alignment.Center) {
                        key(revision) {
                            GlasmioNavigationBar(
                                items = items, selectedKey = selected, onSelected = select,
                                onReselect = select, onExpand = {},
                                compactProgress = remember { mutableFloatStateOf(0f) },
                                compactSize = 56.dp, backdrop = source,
                                style = GlasmioNavigationBarStyle.Portrait,
                                modifier = Modifier.widthIn(max = 510.dp).fillMaxWidth()
                            )
                        }
                    }
                }
            )
        }
    }
}

@Composable
internal fun SamsungTabPreview(dialer: Boolean) {
    val tabs = remember(dialer) { samsungTabItems(dialer) }
    var selected by rememberSaveable(dialer) { mutableIntStateOf(0) }
    val title = if (dialer) "Phone preview" else "Clock preview"
    val landscape = remember(dialer) {
        Brush.linearGradient(
            if (dialer) listOf(Color(0xFF092C38), Color(0xFF126C72), Color(0xFF142848))
            else listOf(Color(0xFF221A4C), Color(0xFF524594), Color(0xFF172743))
        )
    }
    val glow = if (dialer) Color(0xFF66E5C3) else Color(0xFFFFBE8C)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(tabs[selected].label, color = glow, fontSize = 13.sp)
        }
        Box(Modifier.fillMaxWidth().height(106.dp).clip(RoundedCornerShape(22.dp))) {
            SamsungTabGlass(tabs, selected, { index ->
                if (index in tabs.indices) selected = index
            }, preview = true) {
                drawRect(landscape)
                val h = size.height
                val w = size.width
                drawCircle(glow.copy(alpha = .50f), h*.71f, Offset(w*.18f,h*1.22f))
                drawCircle(Color.White.copy(alpha = .13f), h*.85f, Offset(w*.80f,-h*.35f))
                drawLine(glow.copy(alpha = .42f),Offset(w*.34f,h),Offset(w*.53f,0f),h*.075f)
                drawLine(Color.White.copy(alpha = .22f),Offset(w*.39f,h),Offset(w*.58f,0f),h*.014f)
            }
        }
    }
}
