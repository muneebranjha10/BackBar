package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PinReferenceTest {
    @Test fun adjacentTapDurationsNeverSwitchAbruptlyToASecondCurve() {
        for (delete in listOf(false, true)) {
            for (step in 0..100) {
                val u = step / 100f
                var last = PinReference.release(PinKeyFrames.rest, u, delete)
                for (ms in 1..PinKeyFrames.PRESS_MS.toInt()) {
                    val from = PinKeyFrames.contact(PinKeyFrames.rest, true, ms.toFloat() / PinKeyFrames.PRESS_MS, delete)
                    val p = PinReference.release(from, u, delete)
                    assertTrue(abs(last.light - p.light) < .04f)
                    assertTrue(abs(last.scale - p.scale) < .01f)
                    last = p
                }
            }
        }
    }

    @Test fun interruptedReleaseStartsNewPressExactlyAtDisplayedPose() {
        for (hz in listOf(60, 90, 120, 144)) for (delete in listOf(false, true)) {
            var pose = PinKeyFrames.rest
            repeat(45) {
                assertEquals(pose, PinKeyFrames.contact(pose, true, 0f, delete))
                pose = PinKeyFrames.contact(pose, true, 1000f / hz / PinKeyFrames.PRESS_MS, delete)
                assertEquals(pose, PinReference.release(pose, 0f, delete))
                pose = PinReference.release(pose, 1000f / hz / PinKeyFrames.RELEASE_MS, delete)
                assertTrue(pose.light in 0f..1f)
                assertTrue(pose.scale in .95f..1.19f)
            }
            assertEquals(PinKeyFrames.rest, PinReference.release(pose, 1f, delete))
        }
    }

    @Test fun staggerMatchesTheReferenceAndEndsWithNoParticles() {
        assertEquals(6, PinReference.DOTS)
        val order = (0..5).sortedBy { i -> (0..789).first { PinReference.dot(i, it.toFloat()).y > 0 } }
        assertEquals(listOf(0, 1, 4, 3, 5, 2), order)
        for (i in 0..5) {
            assertEquals(1f, PinReference.dot(i, 0f).alpha, 0f)
            assertEquals(0f, PinReference.dot(i, 790f).alpha, 0f)
            assertEquals(0f, PinReference.dot(i, Float.NaN).alpha, 0f)
        }
        assertTrue(PinReference.dot(0, 330f).y > .5f)
        assertTrue(PinReference.dot(2, 330f).y < .12f)
    }

    @Test fun particlesFallAndFadeWithoutCrossingOneAnother() {
        for (i in 0..5) {
            var last = PinReference.dot(i, 0f)
            for (time in 1..789) {
                val p = PinReference.dot(i, time.toFloat())
                assertTrue(p.alpha in 0f..last.alpha)
                assertTrue(p.y in last.y..1f)
                assertTrue(abs(p.x) < 2.7f)
                if (i < 5) assertTrue(p.x < PinReference.dot(i+1, time.toFloat()).x)
                last = p
            }
        }
    }

    @Test fun veryQuickTapAndDeleteStillHaveAVisiblePeak() {
        for (delete in listOf(false, true)) {
            val from = PinKeyFrames.contact(PinKeyFrames.rest, true, .04f, delete)
            assertEquals(from, PinReference.release(from, 0f, delete))
            val peak = PinReference.release(from, PinReference.TAP_RISE_MS.toFloat() / PinKeyFrames.RELEASE_MS, delete)
            assertEquals(1f, peak.light, .001f)
            assertEquals(if (delete) 1.12f else 1.18f, peak.scale, .001f)
            assertEquals(PinKeyFrames.rest, PinReference.release(from, 1f, delete))
        }
    }

    @Test fun longHoldHasNoExtraPulseOnRelease() {
        for (delete in listOf(false, true)) {
            val held = PinKeyFrames.contact(PinKeyFrames.rest, true, 1f, delete)
            assertEquals(held, PinReference.release(held, 0f, delete))
            assertTrue(PinReference.release(held, .1f, delete).light < held.light)
            assertTrue(PinReference.release(held, .38f, delete).scale < 1f)
        }
    }

    @Test fun referenceFitsInAnUnobstructedSlot() {
        val centers = List(4) { (PinReference.FIRST + (PinReference.LAST - PinReference.FIRST) * it / 3) * 2416 }
        val source = centers.map { it - 9 }
        val offsets = PinReference.rowOffsets(2416f, source, List(4) { 180f }, 990f, 2050f)!!
        for (i in offsets.indices) assertEquals(centers[i], source[i] + offsets[i], .01f)
    }

    @Test fun sensorMarginAndEmergencyButtonsStayClearOnCompactDisplays() {
        val centers = listOf(830f, 1060f, 1290f, 1520f)
        val h = listOf(190f, 203f, 199f, 210f)
        for (height in listOf(1680f, 1920f, 2340f, 2416f, 2880f)) {
            val offsets = PinReference.rowOffsets(height, centers, h, 735f, 1625f)!!
            val next = centers.indices.map { centers[it] + offsets[it] }
            assertTrue(next.first() - h.first() / 2 >= 735f)
            assertTrue(next.last() + h.last() / 2 <= 1625f)
            for (i in 1..3) assertTrue(next[i] - next[i-1] >= (h[i] + h[i-1]) / 2)
        }
    }

    @Test fun unknownGridIsLeftAlone() {
        val c = listOf(500f, 700f, 900f, 1100f)
        assertNull(PinReference.rowOffsets(2000f, c, List(4) { 250f }, 0f, 1700f))
        assertNull(PinReference.rowOffsets(2000f, c, List(3) { 100f }, 0f, 1700f))
        assertNull(PinReference.rowOffsets(Float.NaN, c, List(4) { 100f }, 0f, 1700f))
    }

    @Test fun shortSamsungMarginStillLeavesRoomForTheErrorWave() {
        // 44 dp native box, only 10 dp between the box and the keypad.
        for (d in listOf(1f, 2.75f, 3f, 3.5f)) {
            val top = 260f * d
            val key = top + (44f + 10f) * d
            val strip = PinReference.dropStrip(top, 44f*d, key, 245f*d, 780f*d, 4.8f*d)!!
            assertTrue(strip.start - 1.55f * strip.radius > top + 22f*d)
            assertTrue(strip.distance > 12f*d)
            assertTrue(strip.start + strip.distance + strip.radius * 1.55f < key)
        }
    }

    @Test fun spaciousSlotUsesReferenceLineAndTravel() {
        val strip = PinReference.dropStrip(580f, 100f, 1050f, 761f, 2416f, 14.4f)!!
        assertEquals(761f, strip.start, .001f)
        assertEquals(2416f * .061f, strip.distance, .001f)
        assertNull(PinReference.dropStrip(580f, 100f, 646f, 761f, 2416f, 14.4f))
    }

    @Test fun columnsMatchTheClipWithoutSwappingKeys() {
        val centers = listOf(253f, 540f, 827f)
        val offsets = PinReference.columnOffsets(1080f, 120f, 960f, centers, List(3) { 200f })!!
        assertEquals(listOf(270f, 540f, 810f), centers.indices.map { centers[it] + offsets[it] })
        val touching = PinReference.columnOffsets(1080f, 240f, 840f,
            listOf(340f, 540f, 740f), List(3) { 200f })!!
        assertTrue(touching.all { it == 0f })
        assertNull(PinReference.columnOffsets(1080f, 120f, 960f, centers.reversed(), List(3) { 200f }))
    }
}
