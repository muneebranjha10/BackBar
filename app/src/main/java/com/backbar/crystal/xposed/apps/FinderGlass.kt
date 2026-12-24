package com.backbar.crystal.xposed.apps

import android.graphics.Canvas
import android.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.NavigationInnerShadowRenderer
import io.github.neoruaa.glasmio.glass.drawNavigationGlassMaterial

/** Use the Glasmio library on Finder's own HWUI canvas. The native window
 * supplies its blurred backdrop. No copies of app results or user queries. */
internal class FinderGlass(d: Float, private val dark: Boolean) {
    private val colors = defaultGlassColors(dark)
    private val scope = CanvasDrawScope()
    private val density = Density(d)
    private val shadows = NavigationInnerShadowRenderer()
    private val shape = Capsule()
    private val mask = Path()

    fun draw(canvas: Canvas, w: Float, h: Float, opacity: Float) {
        val save = canvas.save()
        try {
            mask.rewind()
            mask.addRoundRect(0f,0f,w,h,h/2,h/2,Path.Direction.CW)
            canvas.clipPath(mask)
            scope.draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(w,h)) {
                drawNavigationGlassMaterial(colors.container, dark, alpha = opacity)
                shadows.draw(this, shape, isDark = dark, alpha = opacity)
            }
        } finally { canvas.restoreToCount(save) }
    }
    fun release() = shadows.release()
}
