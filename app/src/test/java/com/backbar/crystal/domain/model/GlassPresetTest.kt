package com.backbar.crystal.domain.model

import com.backbar.crystal.data.mapper.GlassPrefMapper
import org.junit.Assert.*
import org.junit.Test

class GlassPresetTest {
    @Test fun presetsAreDistinctAndDoNotEnablePreviewControls() {
        val profiles=GlassPreset.entries.map{RecommendedGlassPreset.values(it)}
        assertEquals(4,profiles.distinct().size)
        for(p in profiles){
            assertEquals(false,p[GlassPrefMapper.key(GlassToggle.CRYSTAL_PIN_SURFACES)])
            assertFalse(p.containsKey(GlassPrefMapper.key(GlassToggle.ENABLED)))
            assertFalse(p.containsKey(GlassPrefMapper.key(GlassToggle.QS_JELLY_SLIDERS)))
            assertFalse(p.containsKey(GlassPrefMapper.key(GlassToggle.CLIPBOARD_CRYSTAL)))
        }
    }
}
