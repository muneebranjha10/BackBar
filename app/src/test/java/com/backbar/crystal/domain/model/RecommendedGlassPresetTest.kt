package com.backbar.crystal.domain.model

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.source.PrefKeys
import org.junit.Assert.*
import org.junit.Test

class RecommendedGlassPresetTest {
    @Test fun neverEnablesMasterOrPin() {
        val values = RecommendedGlassPreset.values()
        assertFalse(values.containsKey(PrefKeys.ENABLED))
        assertFalse(values.containsKey(PrefKeys.SWITCH_COLOR_GREEN))
        assertEquals(false,values[PrefKeys.CRYSTAL_PIN_SURFACES])
        assertEquals(false,values[PrefKeys.BOUNCER])
        assertEquals(true,values[PrefKeys.CRYSTAL_SWITCHES])
    }
    @Test fun retiredEffectsStayDisabled() {
        val values = RecommendedGlassPreset.values()
        assertEquals(false, values[PrefKeys.ORIGINAL_SHADE_BACKGROUND])
        assertFalse(values.containsKey(PrefKeys.CRYSTAL_LOCKSCREEN_CARDS))
        assertFalse(values.containsKey(PrefKeys.BACKGROUND_BLUR))
        assertFalse(values.containsKey(PrefKeys.BACKGROUND_DIM))
    }
    @Test fun validStyleAndLevelRanges() {
        val values = RecommendedGlassPreset.values()
        for (p in StyleParam.entries) {
            val value = values.getValue(GlassPrefMapper.key(p)) as Float
            assertTrue(value in 0f..p.max)
        }
        for (level in GlassLevel.entries) {
            val value = values[GlassPrefMapper.key(level)] as? Float ?: continue
            assertTrue(value in level.min..level.max)
        }
        for (surface in GlassSurface.entries) for (param in StyleParam.entries) {
            assertEquals(PrefKeys.INHERIT,values[GlassPrefMapper.key(surface,param)])
        }
        assertEquals(PerformanceMode.BALANCED.ordinal.toFloat(),values[PrefKeys.PERFORMANCE_MODE])
    }
}
