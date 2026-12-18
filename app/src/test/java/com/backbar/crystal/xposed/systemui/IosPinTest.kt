package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class IosPinTest {
    @Test fun missingFrameDuringPressStaysWithinVisibleSession() {
        assertTrue(IosPin.canReuseBackdrop(0,0,true,true,true))
        assertFalse(IosPin.canReuseBackdrop(0,10,true,true,true))
        assertFalse(IosPin.canReuseBackdrop(-1,-1,true,true,true))
        assertFalse(IosPin.canReuseBackdrop(0,0,false,true,true))
        assertFalse(IosPin.canReuseBackdrop(0,0,true,false,true))
        assertFalse(IosPin.canReuseBackdrop(0,0,true,true,false))
    }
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
        val held = IosPin.contact(rest,true,1f)
        assertEquals(1.20f,held.scale,.0001f)
        assertTrue(IosPin.contact(rest,false,.15f).light > .9f)
        for (i in 0..100) {
            val start = IosPin.contact(rest,true,i/100f)
            assertEquals(start,IosPin.contact(start,false,0f))
            for (j in 0..100) {
                val pose = IosPin.contact(start,false,j/100f)
                assertTrue(pose.scale in .969f..1.201f && pose.light in 0f..1f)
            }
            assertEquals(rest,IosPin.contact(start,false,1f))
        }
    }

    @Test fun measuredRimAndExposureRecoverSeparately() {
        fun pulse(ms: Int) = IosPin.contact(PinKeyFrames.rest, false, ms.toFloat() / IosPin.UP)
        for ((ms, ratio) in listOf(56 to 1.11f, 83 to 1.15f, 167 to 1.20f, 222 to 1.19f,
                278 to 1.15f, 333 to 1.09f, 417 to 1.01f, 500 to .97f, 694 to 1f)) {
            assertEquals(ratio, pulse(ms).scale, .003f)
        }
        assertEquals(.59f, pulse(333).light, .005f)
        assertTrue(pulse(500).light > .18f)
        assertEquals(0f, pulse(694).light, .001f)
        assertEquals(PinKeyFrames.rest, pulse(760))
    }

    @Test fun rapidRetapsStayContinuousAndBounded() {
        var p = PinKeyFrames.rest
        repeat(120) { i ->
            assertEquals(p, IosPin.contact(p, true, 0f))
            val held = IosPin.contact(p, true, (i % 10) / 10f)
            assertEquals(held, IosPin.contact(held, false, 0f))
            p = IosPin.contact(held, false, (i % 13) / 13f)
            assertTrue(p.scale in .969f..1.201f && p.light in 0f..1f)
        }
        assertEquals(PinKeyFrames.rest, IosPin.contact(p, false, Float.NaN))
    }

    @Test fun frameRatesRetainPeakAndRecoil() {
        for (hz in listOf(30,60,90,120,144)) {
            val samples = (0..hz).map { IosPin.contact(PinKeyFrames.rest, false, it*1000f/hz/IosPin.UP) }
            assertTrue(samples.maxOf { it.scale } >= 1.19f)
            assertTrue(samples.minOf { it.scale } <= .975f)
            assertEquals(PinKeyFrames.rest, samples.last())
        }
    }
}
