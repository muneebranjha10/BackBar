package com.backbar.crystal.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.backbar.crystal.ui.theme.Surface
import com.backbar.crystal.ui.theme.LocalGlassTint
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.roundToInt

private class CardCache {
    var radius = -1f
    var density = -1f
    var drawable: RootedGlassCard? = null
    fun obtain(d: Float, r: Float, raised: Boolean): RootedGlassCard {
        if (drawable == null || radius != r || density != d) {
            radius = r; density = d
            drawable = RootedGlassCard(d, r, raised)
        }
        return checkNotNull(drawable)
    }
}

@Composable
fun Modifier.glass(backdrop: Backdrop, shape: Shape, tint: (() -> Color)? = null,
    frosted: Boolean = false, exported: LayerBackdrop? = null): Modifier {
    val cache = remember(shape, tint != null) { CardCache() }
    val surface = Surface
    val amount = LocalGlassTint.current
    if (!frosted && exported == null) {
        return drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val radius = if (outline is Outline.Rounded) outline.roundRect.topLeftCornerRadius.x / density else 0f
            val drawable = cache.obtain(density, radius, tint != null)
            drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
            onDrawBehind {
                drawIntoCanvas { drawable.draw(it.nativeCanvas) }
                tint?.let { drawRect(it().copy(alpha = .10f)) }
                if (amount > 0f) drawRect(Color.Black.copy(alpha = .30f * amount))
            }
        }
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            if (frosted) {
                vibrancy()
                blur(4.dp.toPx())
                lens(16.dp.toPx(), 32.dp.toPx(), depthEffect = true)
            }
        },
        highlight = { Highlight.Default.copy(alpha = if (frosted) .5f else 0f) },
        exportedBackdrop = exported,
        onDrawSurface = {
            if (frosted) {
                drawRect(tint?.invoke() ?: surface)
                if (amount > 0f) drawRect(Color.Black.copy(alpha = .30f * amount))
            }
            else {
                val outline = shape.createOutline(size, layoutDirection, this)
                val radius = when (outline) {
                    is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x / density
                    else -> 0f
                }
                val drawable = cache.obtain(density, radius, tint != null)
                val w = size.width.roundToInt()
                val h = size.height.roundToInt()
                if (drawable.bounds.width() != w || drawable.bounds.height() != h)
                    drawable.setBounds(0, 0, w, h)
                drawIntoCanvas { drawable.draw(it.nativeCanvas) }
                tint?.let { drawRect(it().copy(alpha = .10f)) }
                if (amount > 0f) drawRect(Color.Black.copy(alpha = .30f * amount))
            }
        }
    )
}
