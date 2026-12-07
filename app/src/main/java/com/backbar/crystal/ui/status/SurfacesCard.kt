package com.backbar.crystal.ui.status

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.backbar.crystal.R
import com.backbar.crystal.domain.model.ModReport
import com.backbar.crystal.ui.components.AppIcon
import com.backbar.crystal.ui.components.GlassContainer
import com.backbar.crystal.ui.components.StatusGlyph
import com.backbar.crystal.ui.components.StatusTone
import com.backbar.crystal.ui.components.pressable
import com.backbar.crystal.ui.settings.CardShape
import com.backbar.crystal.ui.settings.RowDivider
import com.backbar.crystal.ui.theme.OnInk
import com.backbar.crystal.ui.theme.OnInkMuted

@Composable
internal fun SurfacesCard(mods: List<ModReport>, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val unsupported = mods.count { toneOf(it) == StatusTone.ERROR }
    val paused = mods.count { toneOf(it) == StatusTone.WARNING }
    val active = mods.size - unsupported - paused
    val problems = mods.filter { toneOf(it) != StatusTone.OK }.sortedBy { toneOf(it) != StatusTone.WARNING }
    val chevron by animateFloatAsState(if (expanded) CHEVRON_UP else CHEVRON_DOWN, label = "surfacesChevron")
    GlassContainer(CardShape, modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .pressable(Role.Button) { expanded = !expanded }
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusGlyph(
                when {
                    paused > 0 -> StatusTone.WARNING
                    unsupported > 0 -> StatusTone.ERROR
                    else -> StatusTone.OK
                },
                size = 18.dp
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.surfaces_active, active, mods.size), style = MaterialTheme.typography.titleSmall, color = OnInk)
                Text(summary(unsupported, paused), style = MaterialTheme.typography.bodySmall, color = OnInkMuted)
            }
            AppIcon(R.drawable.ic_chevron, tint = OnInkMuted, size = 18.dp, modifier = Modifier.graphicsLayer { rotationZ = chevron })
        }
        if (!expanded) {
            problems.forEach { mod ->
                RowDivider()
                CompactSurfaceRow(mod)
            }
        }
        AnimatedVisibility(visible = expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                mods.forEach { mod ->
                    RowDivider()
                    CompactSurfaceRow(mod)
                }
            }
        }
    }
}

@Composable
private fun summary(unsupported: Int, paused: Int): String {
    val parts = buildList {
        if (unsupported > 0) add(pluralStringResource(R.plurals.surfaces_unsupported, unsupported, unsupported))
        if (paused > 0) add(pluralStringResource(R.plurals.surfaces_paused, paused, paused))
    }
    return if (parts.isEmpty()) stringResource(R.string.surfaces_all_hooked) else parts.joinToString(SEPARATOR)
}

@Composable
private fun CompactSurfaceRow(mod: ModReport) {
    val tone = toneOf(mod)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusGlyph(tone, size = 14.dp)
        Spacer(Modifier.width(14.dp))
        Text(
            modLabel(mod.name)?.let { stringResource(it) } ?: mod.name,
            style = MaterialTheme.typography.bodyMedium,
            color = OnInk,
            modifier = Modifier.weight(1f)
        )
        Text(
            when (tone) {
                StatusTone.ERROR -> stringResource(R.string.surfaces_row_unsupported)
                StatusTone.WARNING -> stringResource(R.string.surfaces_row_paused)
                else -> pluralStringResource(R.plurals.surfaces_row_hooks, mod.hooks, mod.hooks)
            },
            style = MaterialTheme.typography.bodySmall,
            color = OnInkMuted
        )
    }
}

private fun toneOf(mod: ModReport): StatusTone = when {
    mod.hooks == 0 -> StatusTone.ERROR
    mod.broken -> StatusTone.WARNING
    else -> StatusTone.OK
}

private const val CHEVRON_DOWN = 90f
private const val CHEVRON_UP = -90f
private const val SEPARATOR = " · "
