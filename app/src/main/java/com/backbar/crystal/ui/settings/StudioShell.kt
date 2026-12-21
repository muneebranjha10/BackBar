package com.backbar.crystal.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backbar.crystal.R
import com.backbar.crystal.ui.components.*
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.launch

private val destinations = listOf(
    GlasmioTabItem(StudioTab.HOME, "Home", SfSymbol.HouseFilled),
    GlasmioTabItem(StudioTab.EFFECTS, "Effects", SfSymbol.Sparkles),
    GlasmioTabItem(StudioTab.SETTINGS, "Settings", SfSymbol.Gearshape),
    GlasmioTabItem(StudioTab.ABOUT, "About", SfSymbol.InfoCircle)
)
private val vectorIcons = GlasmioIconResolver { MaterialGlasmioIconResolver.resolve(it) }

@Composable
internal fun StudioShell(
    onStatus: () -> Unit,
    onAppearance: () -> Unit,
    body: LazyListScope.(StudioPage, (EffectGroup) -> Unit) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(StudioTab.HOME) }
    var group by rememberSaveable { mutableStateOf(EffectGroup.LOCK) }
    var menu by remember { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    val page = StudioPage(tab, group)
    val holder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val lists = remember { mutableMapOf<String, LazyListState>() }
    val jump: (EffectGroup) -> Unit = { target ->
        group = target
        tab = StudioTab.EFFECTS
        sheet = false
    }
    BackHandler(enabled = tab != StudioTab.HOME && !sheet && !menu) { tab = StudioTab.HOME }
    CompositionLocalProvider(LocalGlasmioIconResolver provides vectorIcons) {
        BackdropScreen(content = {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (tab == StudioTab.HOME) "LiquidBar" else tab.label,
                        fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
                        color = Color.White, modifier = Modifier.weight(1f))
                    GlassIconButton(R.drawable.ic_section_surfaces, { sheet = true }, description = "Browse effects")
                    Spacer(Modifier.width(8.dp))
                    GlasmioMenu(expanded = menu, onExpandedChange = { menu = it }, itemCount = 3,
                        anchor = { open -> GlassIconButton(R.drawable.ic_more, open, description = "Quick actions") }
                    ) { source, close ->
                        GlasmioMenuItem("Appearance", { close(); onAppearance() }, backdrop = source,
                            icon = { AppIcon(R.drawable.ic_section_tint) })
                        GlasmioMenuItem("Diagnostics", { close(); onStatus() }, backdrop = source,
                            icon = { AppIcon(R.drawable.ic_pulse) })
                        GlasmioMenuItem("About LiquidBar", { close(); tab = StudioTab.ABOUT }, backdrop = source,
                            icon = { AppIcon(R.drawable.ic_info) })
                    }
                }
                AnimatedVisibility(visible = tab == StudioTab.EFFECTS) {
                    GlasmioSegmentedControl(
                        items = remember { EffectGroup.entries.map { it to it.label } },
                        selected = group, onSelected = { group = it }, height = 40.dp,
                        backdrop = LocalBackdrop.current,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
                AnimatedContent(targetState = page, contentKey = { it.key },
                    modifier = Modifier.weight(1f).fillMaxWidth(), label = "LiquidBar pages",
                    transitionSpec = {
                        val sign = if (targetState.order > initialState.order) 1 else -1
                        (slideInHorizontally(tween(265)) { sign * it / 4 } + fadeIn(tween(195))) togetherWith
                            (slideOutHorizontally(tween(205)) { -sign * it / 5 } + fadeOut(tween(135)))
                    }) { shown ->
                    holder.SaveableStateProvider(shown.key) {
                        val list = rememberLazyListState()
                        DisposableEffect(list, shown.key) {
                            lists[shown.key] = list
                            onDispose { lists.remove(shown.key, list) }
                        }
                        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        LazyColumn(Modifier.fillMaxSize(), state = list,
                            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = bottom + 106.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            body(shown, jump)
                        }
                    }
                }
            }
        }, overlay = {
            BoxWithConstraints(Modifier.align(Alignment.BottomCenter).safeDrawingPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp).widthIn(max = 510.dp).fillMaxWidth(),
                contentAlignment = Alignment.Center) {
                val style = if (maxWidth >= 470.dp) GlasmioNavigationBarStyle.Horizontal
                    else GlasmioNavigationBarStyle.Portrait
                GlasmioNavigationBar(
                    items = destinations, selectedKey = tab, onSelected = { tab = it },
                    onReselect = { lists[page.key]?.let { scope.launch { it.animateScrollToItem(0) } } },
                    compactProgress = remember { mutableFloatStateOf(0f) }, compactSize = 56.dp,
                    onExpand = { sheet = true }, style = style,
                    modifier = if (style == GlasmioNavigationBarStyle.Portrait) Modifier.fillMaxWidth() else Modifier
                )
            }
            GlasmioBottomSheet(visible = sheet, onDismissRequest = { sheet = false },
                skipPartiallyExpanded = false, title = "Browse effects") {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 14.dp)) {
                    Text("Browse effects", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    EffectGroup.entries.forEach { entry ->
                        Row(Modifier.fillMaxWidth().pressable(Role.Button) { jump(entry) }
                            .padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(entry.icon(), tint = Color(0xFF91D5FF), size = 25.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(entry.title, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Text(entry.description, fontSize = 13.sp, color = Color(0xFFBCC7D7))
                            }
                            AppIcon(R.drawable.ic_chevron, size = 16.dp)
                        }
                    }
                }
            }
        })
    }
}

internal fun EffectGroup.icon() = when (this) {
    EffectGroup.LOCK -> R.drawable.ic_section_lockscreen
    EffectGroup.ALERTS -> R.drawable.ic_section_notifications
    EffectGroup.SYSTEM -> R.drawable.ic_section_controls
}

@Composable
internal fun GlassStyleMenu(
    title: String, names: List<String>, current: Int, enabled: Boolean, select: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 16.sp,
            modifier = Modifier.weight(1f).padding(end = 8.dp))
        GlasmioMenu(
            expanded = expanded && enabled,
            onExpandedChange = { expanded = it && enabled },
            itemCount = names.size, anchorEnabled = enabled,
            anchor = { open ->
                com.backbar.crystal.ui.components.liquid.LiquidButton(
                    onClick = open, backdrop = LocalBackdrop.current, height = 42.dp,
                    horizontalPadding = 14.dp, enabled = enabled
                ) {
                    Text(names[current], color = Color(0xFFB4DEFF), fontSize = 14.sp)
                    AppIcon(R.drawable.ic_more, size = 16.dp)
                }
            }
        ) { source, close ->
            Column(Modifier.verticalScroll(rememberScrollState())) {
                names.forEachIndexed { index, name ->
                    GlasmioMenuItem(title = name, checked = current == index, backdrop = source,
                        onClick = {
                            close()
                            if (index != current && enabled) select(index)
                        })
                }
            }
        }
    }
}
