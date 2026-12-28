package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class IosPinTest {
    @Test fun opticsContractBeforeTheAfterglowEvenOnNarrowKeypads() {
        for (growth in listOf(.09f,IosPin.GROWTH)) {
            val peak = IosPin.release(PinKeyFrames.rest,0f,167f / IosPin.UP,growth)
            val tail = IosPin.release(PinKeyFrames.rest,0f,500f / IosPin.UP,growth)
            assertEquals(1f,IosPin.expansion(peak.scale,growth),.001f)
            assertEquals(0f,IosPin.expansion(tail.scale,growth),.001f)
            assertTrue(tail.light > .18f)
            val repeat = IosPin.release(tail,0f,167f / IosPin.UP,growth)
            assertEquals(peak.scale,repeat.scale,.001f)
        }
        assertEquals(0f,IosPin.expansion(Float.NaN,.2f),0f)
        assertEquals(0f,IosPin.expansion(1f,0f),0f)
    }

    @Test fun missingFrameDuringPressStaysWithinVisibleSession() {
        assertTrue(IosPin.canReuseBackdrop(0,0,true,true,true))
        assertFalse(IosPin.canReuseBackdrop(0,10,true,true,true))
        assertFalse(IosPin.canReuseBackdrop(-1,-1,true,true,true))
        assertFalse(IosPin.canReuseBackdrop(0,0,false,true,true))
        assertFalse(IosPin.canReuseBackdrop(0,0,true,false,true))
        assertFalse(IosPin.canReuseBackdrop(0,0,true,true,false))
    }
    @Test fun iosIsDefaultAndLegacyLayoutRemainsSelectable() {
        assertEquals(1f, GlassPrefMapper.default(GlassLevel.PIN_DESIGN), 0f)
        assertEquals(PrefKeys.PIN_DESIGN, GlassPrefMapper.key(GlassLevel.PIN_DESIGN))
        assertTrue(PrefKeys.PIN_DESIGN in SyncedPrefKeys.all)
        assertFalse(PrefKeys.PIN_DESIGN in RecommendedGlassPreset.values())
        val old = PinLayoutSpec.create(1080, 2340, 3f, 2200)!!
        assertEquals(270, old.x(0))
        assertEquals(1090, old.y(0))
    }

    @Test fun forestClipGrid() {
        val p = PinLayoutSpec.create(709, 1536, 2f, 1400, true)!!
        assertFalse(p.adjusted)
        assertEquals(136, p.diameter)
        assertEquals(415, p.dotsY)
        assertEquals(314, p.promptY)
        assertEquals(1399, p.emergencyY)
        listOf(165.5f, 354.5f, 543.5f).forEachIndexed { i,x -> assertEquals(x,p.x(i).toFloat(),.6f) }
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

    @Test fun entranceStaysInsideEachRealTouchTarget() {
        for (row in 0..3) for (col in 0..2) {
            var peak = 0f
            for (ms in 0L..IosPin.OPEN) {
                val p = IosPin.entrance(row, col, ms.toFloat() / IosPin.OPEN)
                assertTrue(p.lateral * p.lateral + p.shift * p.shift <= .25f * .25f)
                assertTrue(p.alpha in 0f..1f)
                assertTrue(p.scale in .759f..1.053f)
                val moving = IosPin.entrance(row, col, ms.toFloat() / IosPin.OPEN, true)
                assertEquals(0f, moving.shift, 0f)
                assertEquals(0f, moving.lateral, 0f)
                assertEquals(p.alpha, moving.alpha, 0f)
                peak = maxOf(peak, p.scale)
            }
            assertTrue(peak > 1f)
            assertEquals(PinKeyFrames.rest, IosPin.entrance(row, col, 1f))
        }
    }

    @Test fun entrySpreadsSymmetricallyAndZeroFollowsLast() {
        val left = IosPin.entrance(0, 0, .15f)
        val right = IosPin.entrance(0, 2, .15f)
        assertTrue(left.lateral > 0f)
        assertEquals(-left.lateral, right.lateral, 0f)
        assertEquals(0f, IosPin.entrance(3, 1, .15f).alpha, 0f)
        assertTrue(left.alpha > IosPin.entrance(2, 1, .15f).alpha)
        assertTrue(IosPin.entrance(3, 1, .30f).shift < 0f)
        for (row in 0..3) {
            var alpha = 0f
            for (ms in 0..400) {
                val p = IosPin.entrance(row, 1, ms / 400f)
                assertTrue(p.alpha >= alpha)
                alpha = p.alpha
            }
            assertEquals(1f, alpha, 0f)
        }
    }

    @Test fun interruptedOpeningFinishesOnTarget() {
        for (ms in 0..400 step 5) {
            val p = IosPin.entrance(3, 1, ms / 400f)
            val held = IosPin.contact(p, true, 1f)
            assertEquals(1f, held.alpha, 0f)
            assertEquals(0f, held.shift, 0f)
            assertEquals(PinKeyFrames.rest, IosPin.release(p, 15f, 1f, .08f))
        }
    }

    @Test fun compressedGridsKeepSpaceEvenWithTwoNeighboringPulses() {
        for (width in listOf(720, 1080, 1440)) {
            val height = width * 13 / 6
            for (limit in listOf(1713, 1778, 1950, 2140)) {
                val p = PinLayoutSpec.create(width, height, width/360f, limit*width/1080, true)!!
                val growth = IosPin.growth(p.diameter, p.spacing)
                assertTrue(growth > 0f && growth <= IosPin.GROWTH)
                for (i in 0..240) {
                    val t = i/240f
                    val entry = IosPin.entrance(3, 1, t)
                    val press = IosPin.contact(entry, true, t, growth)
                    val released = IosPin.contact(press, false, t, growth)
                    val maximum = maxOf(entry.scale, press.scale, released.scale)
                    assertTrue(maximum * p.diameter + .03f*p.diameter < p.spacing)
                }
            }
        }
        assertEquals(0f, IosPin.growth(0, 0), 0f)
        assertEquals(0f, IosPin.growth(180, 170), 0f)
        val glow = IosPin.contact(PinKeyFrames.rest, false, .18f, 0f)
        assertTrue(glow.light > 0f)
        assertEquals(1f, glow.scale, 0f)
    }

    @Test fun removedFingerprintsLowerTheIosRowsWithoutChangingLabels() {
        val removed = PinLegibility.fingerprintActive(true, false)
        val disabled = PinLegibility.fingerprintActive(false, true)
        val active = PinLegibility.fingerprintActive(true, true)
        assertEquals(false, removed)
        assertEquals(false, disabled)
        assertEquals(true, active)
        assertNull(PinLegibility.fingerprintActive(null, null))
        assertTrue(PinLegibility.lowerRows(true, removed, null))
        assertTrue(PinLegibility.lowerRows(false, null, null))
        assertFalse(PinLegibility.lowerRows(true, null, null))
        assertFalse(PinLegibility.lowerRows(true, removed, 1700))
        assertFalse(PinLegibility.lowerRows(true, active, null))
        val lower = PinLayoutSpec.create(1080, 2340, 3f, 2120, true, lowerRows = true)!!
        val regular = PinLayoutSpec.create(1080, 2340, 3f, 2120, true)!!
        assertEquals(listOf(1090, 1342, 1594, 1846), List(4) { lower.y(it) })
        assertEquals(regular.fontPixels, lower.fontPixels, 0f)
        assertEquals(regular.diameter, lower.diameter)
        assertTrue(lower.bottom < lower.emergencyY)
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
        assertEquals(.64f, pulse(333).light, .005f)
        assertTrue(pulse(500).light > .18f)
        assertEquals(.03f, pulse(694).light, .001f)
        assertEquals(PinKeyFrames.rest, pulse(760))
    }

    @Test fun earlyLiftKeepsTheOriginalTimeline() {
        for (down in listOf(0f, 8f, 42f, 86f, 111f, 167f, 180f)) {
            for (ms in listOf(0f, 16f, 55f, 110f, 180f, 360f, 600f, 760f)) {
                val expected = IosPin.contact(PinKeyFrames.rest, false, (down + ms) / IosPin.UP)
                val actual = IosPin.release(PinKeyFrames.rest, down, ms / IosPin.UP, .20f)
                assertEquals(expected.scale, actual.scale, .0001f)
                assertEquals(expected.light, actual.light, .0001f)
            }
        }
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
