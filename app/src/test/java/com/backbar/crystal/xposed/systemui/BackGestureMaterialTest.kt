package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import org.junit.Assert.*
import org.junit.Test

class BackGestureMaterialTest {
    @Test fun glassAlwaysUsesSharpPixelsRegardlessOfGlobalBlur() {
        for (d in listOf(1f, 2.8125f, 3f, 4f)) for (radius in listOf(0f, 12f, 40f)) {
            val surface = SurfaceStyle(radius*d, LiquidGlassStyle(overlay = true))
            val clear = BackGestureMaterial.resolve(surface, false, d)
            assertEquals(0f, clear.blurRadiusPx, 0f)
            assertTrue(clear.style.crystal && !clear.style.overlay)
            assertEquals(1.25f, clear.style.refraction, 0f)
            assertTrue(clear.style.rimWidthScale in 1f..1.85f)
        }
    }
    @Test fun modeSwitchKeepsBlurAndGlassIndependent() {
        for (radius in listOf(0f, 36f, 120f)) {
            val surface = SurfaceStyle(radius, LiquidGlassStyle(refraction = 1.2f))
            val clear = BackGestureMaterial.resolve(surface, false, 3f)
            val blur = BackGestureMaterial.resolve(surface, true, 3f)
            assertEquals(maxOf(radius, 36f), blur.blurRadiusPx, 0f)
            assertEquals(0f, blur.style.refraction, 0f)
            assertEquals(0f, blur.style.reflection, 0f)
            assertEquals(.12f, blur.style.rim, 0f)
            assertEquals(clear, BackGestureMaterial.resolve(surface, false, 3f))
            assertEquals(1.5f, clear.style.refraction, .001f)
            assertEquals(1.2f, surface.style.refraction, 0f)
        }
    }
    @Test fun zeroedPresetCannotTurnTheLensIntoFlatTint() {
        val surface = SurfaceStyle(32f, LiquidGlassStyle(refraction = 0f, reflection = 0f, rim = 0f))
        val style = BackGestureMaterial.resolve(surface, false, 3f).style
        assertTrue(style.refraction >= 1f && style.rim > 0f && style.reflection > 0f)
    }
}
