package com.backbar.crystal.domain.model

import org.junit.Test
import org.junit.Assert.*
import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys

class CoverClockDesignTest {
    @Test fun safeDefaultsAndBounds() {
        assertFalse(CoverClockDesign.of(Float.NaN,Float.NaN,Float.NaN,Float.NaN).custom)
        val d=CoverClockDesign.of(4f,99f,-1f,900f)
        assertTrue(d.custom)
        assertEquals(38f,d.size,0f)
        assertEquals(8f,d.position,0f)
        assertEquals(360f,d.hue,0f)
    }
    @Test fun settingsAreSyncedToLauncher() {
        for(level in listOf(GlassLevel.COVER_CLOCK_STYLE,GlassLevel.COVER_CLOCK_SIZE,GlassLevel.COVER_CLOCK_POSITION,GlassLevel.COVER_CLOCK_COLOR))
            assertTrue(GlassPrefMapper.key(level) in SyncedPrefKeys.all)
    }
}
