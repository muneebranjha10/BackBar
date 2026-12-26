package com.backbar.crystal.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import io.github.neoruaa.glasmio.glass.render.effects.lens
import io.github.neoruaa.glasmio.glass.render.highlight.Highlight

/** Synthetic optical preview, adapted to LiquidBar instead of volume controls. */
@Composable
internal fun RootedStyleHero(modifier: Modifier = Modifier) {
    val backdrop = rememberLayerBackdrop()
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize().layerBackdrop(backdrop)) {
            val center = Offset(size.width * .5f, size.height * .5f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF526885), Color(0xFF222A3D), Color.Transparent),
                center, size.height * .62f), size.height * .62f, center)
            drawLine(Color(0xFF879DBF), Offset(size.width*.23f,size.height*.73f), Offset(size.width*.68f,size.height*.13f),
                strokeWidth = 17.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color(0xFF827795), Offset(size.width*.40f,size.height*.86f), Offset(size.width*.78f,size.height*.35f),
                strokeWidth = 13.dp.toPx(), cap = StrokeCap.Round)
        }
        listOf(Triple(-57, 52, -12f), Triple(57, 58, 12f), Triple(0, 86, 0f)).forEach { (x, diameter, tilt) ->
            Box(Modifier.offset(x = x.dp).size(diameter.dp).graphicsLayer { rotationZ = tilt }
                .drawBackdrop(backdrop = backdrop, shape = { CircleShape },
                    effects = { lens(10.dp.toPx(), 18.dp.toPx(), chromaticAberration = true) },
                    highlight = { Highlight.Default },
                    onDrawSurface = { drawRect(Color(0x22141A22)) }), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size((diameter*.32f).dp)) {
                    val a = Offset(size.width*.64f, size.height*.12f)
                    val mid = Offset(size.width*.26f, size.height*.5f)
                    val z = Offset(size.width*.64f, size.height*.88f)
                    drawLine(Color(0xFFF0F4FF), a, mid, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color(0xFFF0F4FF), mid, z, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
    }
}
