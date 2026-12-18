package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class IosPinTest {
    @Test fun colorOsIsPreservedUntilExplicitlyChanged() {
        assertEquals(0f, GlassPrefMapper.default(GlassLevel.PIN_DESIGN), 0f)
        assertEquals(PrefKeys.PIN_DESIGN, GlassPrefMapper.key(GlassLevel.PIN_DESIGN))
        assertTrue(PrefKeys.PIN_DESIGN in SyncedPrefKeys.all)
        assertFalse(PrefKeys.PIN_DESIGN in RecommendedGlassPreset.values())
        val old = PinLayoutSpec.create(1080, 2340, 3f, 2200)!!
        assertEquals(270, old.x(0))
        assertEquals(1090, old.y(0))
    }

    @Test fun measuredScreenshot() {
        val p = PinLayoutSpec.create(709, 1536, 2f, 1400, true)!!
        assertFalse(p.adjusted)
        assertEquals(136, p.diameter)
        assertEquals(429, p.dotsY)
        assertEquals(314, p.promptY)
        assertEquals(1399, p.emergencyY)
        listOf(174.5f, 354.5f, 534.5f).forEachIndexed { i,x -> assertEquals(x,p.x(i).toFloat(),.6f) }
        listOf(614,787,961,1134).forEachIndexed { i,y -> assertEquals(y,p.y(i)) }
    }

    @Test fun s23LeavesSensorAreaFree() {
        for (limit in listOf(1713,1778,1950,2140)) {
            val p = PinLayoutSpec.create(1080,2340,3f,limit,true)!!
            assertTrue(p.diameter >= 144)
            assertTrue(p.bottom < limit)
            assertTrue(p.inputTop > p.dotsY)
            for (i in 0..2) assertTrue(p.top(i) + p.diameter < p.top(i+1))
        }
        assertNull(PinLayoutSpec.create(2340,1080,3f,1000,true))
    }

    @Test fun legendFollowsStaticNumerals() {
        assertEquals("ABC", IosPin.legend("2"))
        assertEquals("PQRS", IosPin.legend("٧"))
        assertEquals("WXYZ", IosPin.legend("9"))
        listOf("0","1","","OK").forEach { assertEquals("", IosPin.legend(it)) }
    }

    @Test fun fanSpringsOutAndZeroTrails() {
        assertTrue(IosPin.entrance(0,0,0f).lateral > 0f)
        assertTrue(IosPin.entrance(0,0,100f/710f).lateral < 0f)
        assertTrue(IosPin.entrance(3,1,345f/710f).shift > .30f)
        for (i in 0..3) assertEquals(PinKeyFrames.rest, IosPin.entrance(i,1,1f))
    }

    @Test fun holdAndReleaseIncludingSubframeTap() {
        val rest = PinKeyFrames.rest
        val held = IosPin.contact(rest,true,1f,.06f)
        assertEquals(1.06f,held.scale,.0001f)
        assertTrue(IosPin.contact(rest,false,.12f,.06f).light > .9f)
        for (i in 0..100) {
            val start = IosPin.contact(rest,true,i/100f,.06f)
            assertEquals(start,IosPin.contact(start,false,0f,.06f))
            for (j in 0..100) {
                val pose = IosPin.contact(start,false,j/100f,.06f)
                assertTrue(pose.scale in .97f..1.1f && pose.light in 0f..1f)
            }
            assertEquals(rest,IosPin.contact(start,false,1f,.06f))
        }
    }
}
