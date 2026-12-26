package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PinLayoutSpecTest {
    @Test fun clipCoordinatesAreIndependentOfOriginalSamsungRows() {
        val spec = PinLayoutSpec.create(1080, 2416, 3f, 2160)!!
        assertEquals(203, spec.diameter)
        assertEquals(0, spec.lift)
        assertEquals(listOf(270, 540, 810), List(3) { spec.x(it) })
        assertEquals(listOf(1126, 1386, 1646, 1906), List(4) { spec.y(it) })
        assertEquals(761, spec.dotsY)
        assertEquals(553, spec.promptY)
        assertEquals(88f, spec.fontPixels, .1f)
        assertEquals(60f, spec.promptPixels, .1f)
        assertEquals(42f, spec.emergencyPixels, .1f)
        assertEquals(3.2f, spec.rimPixels, .01f)
    }

    @Test fun s23ScalesEachAxisToItsOwnReference() {
        val spec = PinLayoutSpec.create(1080, 2340, 3f, 2120)!!
        assertEquals(listOf(1090, 1342, 1594, 1846), List(4) { spec.y(it) })
        assertEquals(737, spec.dotsY)
        assertEquals(536, spec.promptY)
        assertEquals(203, spec.diameter)
        assertEquals(0, spec.lift)
    }

    @Test fun reservedAreaRaisesAllControlsTogetherWithoutDistortion() {
        val ideal = PinLayoutSpec.create(1080, 2340, 3f, 2150)!!
        val adjusted = PinLayoutSpec.create(1080, 2340, 3f, 1910)!!
        assertTrue(adjusted.lift > 0)
        for (row in 0..3) assertEquals(ideal.y(row) - adjusted.lift, adjusted.y(row))
        assertEquals(ideal.diameter, adjusted.diameter)
        assertTrue(adjusted.bottom < 1910)
        assertTrue(adjusted.inputTop > adjusted.dotsY)
        assertNull(PinLayoutSpec.create(1080, 2340, 3f, 1500))
    }

    @Test fun unsupportedAndUnmeasuredSurfacesKeepOriginalBounds() {
        for (pair in listOf(0 to 2340, 1080 to 0, 2340 to 1080, 1440 to 1600, 360 to 960)) {
            assertNull(PinLayoutSpec.create(pair.first, pair.second, 3f, pair.second))
        }
        assertNull(PinLayoutSpec.create(1080, 2340, Float.NaN, 2110))
        assertNull(PinLayoutSpec.create(1080, 2340, 5f, 2110))
    }

    @Test fun adjacentTouchRegionsStaySeparateAcrossDensities() {
        for (width in listOf(720, 1080, 1440)) for (ratio in listOf(2f, 2.167f, 2.237f, 2.4f)) {
            val h = (width*ratio).toInt()
            val plan = PinLayoutSpec.create(width, h, width/360f, (h*.91f).toInt())!!
            for (i in 0..1) assertTrue(plan.left(i+1) > plan.left(i) + plan.diameter)
            for (i in 0..2) assertTrue(plan.top(i+1) > plan.top(i) + plan.diameter)
            assertTrue(plan.inputTop > plan.dotsY)
            assertTrue(plan.bottom < .91f*h)
        }
    }

    @Test fun extendedHoldTravelsInTwoAxesThenRecoilsFromCurrentPoint() {
        for (top in listOf(true, false)) {
            val p = PinKeyFrames.sustain(PinKeyFrames.rest, .5f, false, top)
            assertEquals(1.185f, p.scale, .001f)
            assertTrue(abs(p.lateral) > .04f && abs(p.shift) > .05f)
            assertTrue(p.lateral * p.shift < 0f)
            assertEquals(p, PinReference.release(p, 0f, false))
            val rebound = PinReference.release(p, 244f/PinKeyFrames.RELEASE_MS, false)
            assertEquals(.93f, rebound.scale, .003f)
            assertTrue(p.lateral * rebound.lateral < 0f)
            assertEquals(1.022f, PinReference.release(p, 456f/PinKeyFrames.RELEASE_MS, false).scale, .003f)
            assertEquals(PinKeyFrames.rest, PinReference.release(p, 1f, false))
        }
    }

    @Test fun longHoldReversesAndRestsWithoutRepeating() {
        fun pose(t: Float) = PinKeyFrames.sustain(PinKeyFrames.rest, t, false, true)
        assertTrue(pose(.4f).lateral < -.07f)
        assertTrue(pose(.95f).lateral > .06f)
        assertEquals(pose(1f),pose(5f))
        assertEquals(PinKeyFrames.erase, PinKeyFrames.sustain(PinKeyFrames.rest, 1f, true, false))
    }

    @Test fun rapidInterruptionsRetargetWithoutJumping() {
        for (hz in listOf(60,90,120,144)) for (top in listOf(true,false)) {
            var p = PinKeyFrames.rest
            for (f in 1..100) {
                assertEquals(p, PinKeyFrames.sustain(p, 0f, false, top))
                p = PinKeyFrames.sustain(p, f * 1000f / hz / PinKeyFrames.HOLD_MS, false, top)
                assertEquals(p, PinReference.release(p, 0f, false))
                p = PinReference.release(p, 1000f / hz / PinKeyFrames.RELEASE_MS, false)
                assertTrue(p.light in 0f..1f && p.scale in .92f..1.19f)
                assertTrue(abs(p.lateral) <= .09f && abs(p.shift) <= .11f)
            }
        }
    }

    @Test fun alignedErrorParticlesStartAtActualIndicatorLine() {
        val strip = PinReference.dropStrip(701f,120f,1025f,761f,2416f,14.4f,true)!!
        assertEquals(761f, strip.start, .01f)
        assertEquals(147.38f, strip.distance, .1f)
        assertTrue(strip.start + strip.distance + 2 * strip.radius < 1025f)
    }

    @Test fun multilineMessageKeepsOriginalPromptAndClearsIndicators() {
        val plan = PinLayoutSpec.create(1080, 2340, 3f, 2150)!!
        assertEquals(536, plan.messageTop(280,670,80)!! + 40)
        assertEquals(536, plan.messageTop(280,670,160)!! + 80)
        assertEquals(670, plan.messageTop(280,670,325)!! + 325)
        assertNull(plan.messageTop(280,670,410))
    }

    @Test fun largeSensorMarginFitsWhenSafe() {
        for (end in listOf(1750, 1800, 1850, 1900, 1950)) {
            val plan = PinLayoutSpec.create(1080, 2340, 3f, end)!!
            assertTrue(plan.adjusted)
            assertTrue(plan.bottom + plan.diameter * .17f < end)
            assertTrue(plan.inputTop > plan.dotsY)
            assertTrue(plan.diameter >= 144)
            for (i in 0..2) assertTrue(plan.y(i+1) - plan.y(i) >= plan.diameter * 1.12f)
        }
    }

    @Test fun earlyReleaseKeepsDriftWhileCompletingTheTap() {
        val p = PinKeyFrames.sustain(PinKeyFrames.rest, 132f/1020f, false, true)
        assertEquals(p.lateral, PinReference.release(p, .001f, false).lateral, .00001f)
        assertEquals(p.shift, PinReference.release(p, .001f, false).shift, .00001f)
    }

    @Test fun subFramePressStillShowsAnAnimatedRelease() {
        assertEquals(PinKeyFrames.Phase.RELEASE, PinKeyFrames.phase(false, false, false, pulse = true))
        assertEquals(PinKeyFrames.Phase.PRESS, PinKeyFrames.phase(true, false, true, pulse = true))
        assertEquals(PinKeyFrames.Phase.KEEP, PinKeyFrames.phase(false, true, true, pulse = true))
        val peak = PinReference.release(PinKeyFrames.rest, 68f / PinKeyFrames.RELEASE_MS, false)
        assertEquals(1.185f, peak.scale, .001f)
        assertEquals(1f, peak.light, .001f)
    }

    @Test fun renderMetricsPreservePreviewProportions() {
        for (w in listOf(720, 1080, 1440)) {
            val h = (w * (2416f / 1080f)).toInt()
            val spec = PinLayoutSpec.create(w, h, w/360f, h)!!
            assertEquals(w * 88f/1080f, spec.fontPixels, .35f)
            assertEquals(w * 60f/1080f, spec.promptPixels, .01f)
            assertEquals(w * 42f/1080f, spec.emergencyPixels, .01f)
            assertEquals(spec.diameter * 3.2f/203f, spec.rimPixels, .01f)
        }
    }
}
