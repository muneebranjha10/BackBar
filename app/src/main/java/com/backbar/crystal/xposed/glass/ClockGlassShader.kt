package com.backbar.crystal.xposed.glass

import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader

internal object ClockGlassShader {

    const val CLOCK = "clock"
    const val WALLPAPER = "wallpaper"
    const val REFRACTION_RATIO = 0.18f
    const val MAX_EDGE_DP = 9f
    const val MAX_REFRACTION_DP = 11f

    fun edge(shortSide: Float, density: Float): Float = minOf(shortSide * REFRACTION_RATIO, MAX_EDGE_DP * density)

    fun effect(
        shader: RuntimeShader,
        wallpaper: BitmapShader,
        mask: ClockMask,
        shortSide: Float,
        density: Float,
        refraction: Float,
        reflection: Float,
        rim: Float,
        tint: Float
    ): RenderEffect {
        shader.setInputShader(WALLPAPER, wallpaper)
        LiquidGlassEngine.bind(shader, mask, edge(shortSide, density),
            minOf(shortSide * REFRACTION_RATIO, MAX_REFRACTION_DP * density) * refraction,
            reflection, rim, tint)
        return RenderEffect.createRuntimeShaderEffect(shader, CLOCK)
    }

    const val SOURCE = """
        uniform shader clock;
        uniform shader wallpaper;
        half3 backdrop(float2 p) { return wallpaper.eval(p).rgb; }
    """ + LiquidGlassEngine.PASS
}
