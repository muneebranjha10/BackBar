package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.View
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import java.util.Collections
import java.util.WeakHashMap

object BackGestureGlass {

    private const val BACK_PANEL = "${SystemUiModule.PACKAGE}.navigationbar.gestural.BackPanel"
    private const val SAMSUNG_PANEL = "${SystemUiModule.PACKAGE}.navigationbar.gestural.SamsungBackPanel"
    private const val POSITION = "pos"
    private const val RADII = 8

    private val panels = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val radii = FloatArray(RADII)
    private val drawing = ThreadLocal<Boolean>()
    private var filterTint = Float.NaN
    private var filter: ColorMatrixColorFilter? = null

    fun install(): Int = listOf(BACK_PANEL, SAMSUNG_PANEL).sumOf { name ->
        HookEnv.findClass(name).hookAll("onDraw") { chain ->
            val panel = chain.thisObject as? View
            val canvas = chain.args.firstOrNull() as? Canvas
            if (panel == null || canvas == null || drawing.get() == true) return@hookAll chain.proceed()
            drawing.set(true)
            try {
            if (!GlassConfig.backGestureActive || !canvas.isHardwareAccelerated || !panel.isShown) {
                ComposeLiquidGlass.stopCrystalView(panel)
                return@hookAll chain.proceed()
            }
            // Custom gesture icons are drawn as a complete drawable on Samsung.
            val icon = if (panel.field("isLeftPanel") == true) "leftIcon" else "rightIcon"
            if (panel.field(icon) != null) {
                ComposeLiquidGlass.stopCrystalView(panel)
                return@hookAll chain.proceed()
            }
            val paint = panel.field("arrowBackgroundPaint") as? Paint
                ?: return@hookAll chain.proceed()
            if (panels.add(panel)) {
                panel.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = Unit
                    override fun onViewDetachedFromWindow(v: View) { ComposeLiquidGlass.stopCrystalView(v) }
                })
            }
            val saveCount = canvas.save()
            val drawn = try {
                Guard.run("BackGestureGlass.panel", false) { drawPanel(panel, canvas) }
            } finally {
                canvas.restoreToCount(saveCount)
            }
            // Never remove stock material unless a live frame was drawn successfully.
            if (!drawn) return@hookAll chain.proceed()
            val originalFilter = paint.colorFilter
            try {
                paint.colorFilter = filterFor(0f)
                chain.proceed()
            } finally {
                paint.colorFilter = originalFilter
            }
            } finally { drawing.remove() }
        }
    }

    fun refresh() {
        mainHandler.post { panels.toList().forEach { panel ->
            if (!GlassConfig.backGestureActive) ComposeLiquidGlass.stopCrystalView(panel)
            panel.invalidate()
        } }
    }

    private fun drawPanel(panel: View, canvas: Canvas): Boolean {
        val alpha = panel.position("backgroundAlpha") ?: return false
        if (!alpha.isFinite() || alpha <= 0f) {
            ComposeLiquidGlass.stopCrystalView(panel)
            return false
        }
        val edge = panel.position("backgroundEdgeCornerRadius") ?: return false
        val far = panel.position("backgroundFarCornerRadius") ?: return false
        val halfHeight = (panel.position("backgroundHeight") ?: return false) / 2f
        val width = panel.position("backgroundWidth") ?: return false
        val pivot = panel.position("scalePivotX") ?: return false
        val shiftX = panel.position("horizontalTranslation") ?: return false
        val shiftY = panel.position("verticalTranslation") ?: return false
        val scale = panel.position("scale") ?: return false
        if (!width.isFinite() || !halfHeight.isFinite() || !scale.isFinite() ||
            !edge.isFinite() || !far.isFinite() || !pivot.isFinite() || !shiftX.isFinite() || !shiftY.isFinite() ||
            width <= 0f || halfHeight <= 0f || scale <= 0f) {
            ComposeLiquidGlass.stopCrystalView(panel)
            return false
        }

        val start = pivot + (0f - pivot) * scale + shiftX
        val end = pivot + (width - pivot) * scale + shiftX
        val centerY = panel.height * 0.5f + shiftY
        val top = centerY - halfHeight * scale
        val bottom = centerY + halfHeight * scale
        val leftPanel = panel.field("isLeftPanel") == true
        val left = if (leftPanel) start else panel.width - end
        val right = if (leftPanel) end else panel.width - start
        val edgeRadius = edge * scale
        val farRadius = far * scale
        val startRadius = if (leftPanel) edgeRadius else farRadius
        val endRadius = if (leftPanel) farRadius else edgeRadius
        radii[0] = startRadius
        radii[1] = startRadius
        radii[2] = endRadius
        radii[3] = endRadius
        radii[4] = endRadius
        radii[5] = endRadius
        radii[6] = startRadius
        radii[7] = startRadius

        val surface = GlassConfig.surface(PrefKeys.BACK_GESTURE)
        val blur = GlassConfig.backBarLiveBlur
        val material = BackGestureMaterial.resolve(surface, blur, panel.resources.displayMetrics.density)
        // Keep the same capture exclusions, clipping and stock arrow for both modes.
        return ComposeLiquidGlass.drawView(
            panel,
            canvas,
            left,
            top,
            right - left,
            bottom - top,
            radii,
            material.blurRadiusPx,
            Color.argb((GlassConfig.backGestureTint * 255f).toInt().coerceIn(0, 255), 9, 12, 17),
            material.style,
            alpha.coerceIn(0f, 1f),
            // Keep the bitmap shader separate from the blur RenderEffect on mode switches.
            key = if (blur) 0 else 1,
            stableCapture = true
        )
    }

    private fun View.position(name: String): Float? = field(name)?.field(POSITION) as? Float

    private fun filterFor(tint: Float): ColorMatrixColorFilter {
        filter?.takeIf { filterTint == tint }?.let { return it }
        val matrix = ColorMatrix()
        matrix.setScale(1f, 1f, 1f, tint.coerceIn(0f, 1f))
        return ColorMatrixColorFilter(matrix).also {
            filter = it
            filterTint = tint
        }
    }
}
