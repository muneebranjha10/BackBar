package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class PinKeyFramesTest {
    @Test fun deleteReappearingDoesNotReplayArrivalAndHoldingDoesNotRepeatThePulse() {
        assertEquals(PinKeyFrames.Phase.ARRIVE, PinKeyFrames.phase(true, false, false))
        assertEquals(PinKeyFrames.Phase.KEEP, PinKeyFrames.phase(false, false, false))
        assertEquals(PinKeyFrames.Phase.PRESS, PinKeyFrames.phase(true, false, true))
        assertEquals(PinKeyFrames.Phase.PRESS, PinKeyFrames.phase(false, false, true))
        repeat(240) {
            assertEquals(PinKeyFrames.Phase.KEEP, PinKeyFrames.phase(false, true, true))
        }
        assertEquals(PinKeyFrames.Phase.RELEASE, PinKeyFrames.phase(false, true, false))
    }

    @Test fun isolatedOptInIsSyncedAndNotResetByPreset() {
        assertFalse(GlassPrefMapper.default(GlassToggle.PIN_KEY_MOTION))
        assertEquals(PrefKeys.PIN_KEY_MOTION, GlassPrefMapper.key(GlassToggle.PIN_KEY_MOTION))
        assertNotEquals(PrefKeys.CRYSTAL_PIN_SURFACES, PrefKeys.PIN_KEY_MOTION)
        assertTrue(PrefKeys.PIN_KEY_MOTION in SyncedPrefKeys.all)
        assertFalse(RecommendedGlassPreset.values().containsKey(PrefKeys.PIN_KEY_MOTION))
    }

    @Test fun riseOvershootThenRest() {
        assertEquals(0f, PinKeyFrames.entrance(0f).alpha, 0f)
        assertEquals(1f, PinKeyFrames.entrance(.3f).alpha, 0f)
        assertTrue(PinKeyFrames.entrance(0f).shift > 0f)
        assertTrue(PinKeyFrames.entrance(.30f).shift < -.1f)
        assertTrue(PinKeyFrames.entrance(.30f).scale > 1f)
        assertEquals(PinKeyFrames.rest, PinKeyFrames.entrance(1f))
    }

    @Test fun heldKeyGrowsLightsAndSpringsBack() {
        val hold = PinKeyFrames.contact(PinKeyFrames.rest, true, 1f)
        assertEquals(1.185f, hold.scale, .001f)
        assertEquals(1f, hold.light, 0f)
        assertTrue(PinKeyFrames.contact(hold, false, .37f).scale < 1f)
        assertEquals(PinKeyFrames.rest, PinKeyFrames.contact(hold, false, 1f))
    }

    @Test fun fastReversalIsContinuousAtAnyFrameRate() {
        for (hz in listOf(60, 90, 120, 144)) {
            var pose = PinKeyFrames.entrance(.13f)
            repeat(40) { i ->
                val down = i % 2 == 0
                assertEquals(pose, PinKeyFrames.contact(pose, down, 0f))
                val duration = if (down) PinKeyFrames.PRESS_MS else PinKeyFrames.RELEASE_MS
                pose = PinKeyFrames.contact(pose, down, 1000f / hz / duration)
                assertTrue(pose.scale in .80f..1.20f)
                assertTrue(pose.alpha in .34f..1f)
                assertTrue(pose.light in 0f..1f)
            }
            assertEquals(PinKeyFrames.rest, PinKeyFrames.contact(pose,false,1f))
        }
    }

    @Test fun timesOutOfRangeCannotLeaveAKeyTransformed() {
        for (time in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, 2f)) {
            assertEquals(PinKeyFrames.rest, PinKeyFrames.entrance(time))
            assertEquals(PinKeyFrames.rest, PinKeyFrames.contact(PinKeyFrames.held, false, time))
        }
    }

    @Test fun onlyKnownSamsungGridCanExtendBeyondRows() {
        assertTrue(PinKeyFrames.samsungRows(listOf(3, 3, 3, 1)))
        assertFalse(PinKeyFrames.samsungRows(listOf(3, 3, 3, 3)))
        assertFalse(PinKeyFrames.samsungRows(listOf(3, 3, 3)))
        assertFalse(PinKeyFrames.samsungRows(listOf(2, 4, 3, 1)))
        assertFalse(PinKeyFrames.samsungRows(emptyList()))
    }

    @Test fun nativeEntranceDoesNotDuplicateThePlatformFadeOrSlide() {
        for (i in 0..120) {
            val pose = PinKeyFrames.entrance(i / 120f, nativeArrival = true)
            assertEquals(1f, pose.alpha, 0f)
            assertTrue(pose.shift in -.218f..0f)
            assertTrue(pose.scale in .98f..1.161f)
        }
        assertEquals(PinKeyFrames.rest, PinKeyFrames.entrance(1f, nativeArrival = true))
    }

    @Test fun nativeSpringStillWorksWhenTappedDuringTheSystemAnimation() {
        val peak = PinKeyFrames.entrance(.3f, nativeArrival = true)
        assertTrue(peak.scale > 1.05f && peak.shift < 0f)
        assertEquals(peak, PinKeyFrames.contact(peak, true, 0f))
        val contact = PinKeyFrames.contact(peak, true, .46f)
        assertTrue(contact.scale > peak.scale)
        assertEquals(contact, PinKeyFrames.contact(contact, false, 0f))
        assertEquals(PinKeyFrames.rest, PinKeyFrames.contact(contact, false, 1f))
    }

    @Test fun glassRimFollowsTheActualCircle() {
        for (width in listOf(121, 154, 209, 256)) {
            for (stroke in listOf(.75f, 1.5f, 2.25f)) {
                val r = PinKeyFrames.radius(width, width + 10, stroke)
                assertEquals(width.toFloat(), 2 * r + stroke, .0001f)
                assertEquals(r, PinKeyFrames.radius(width + 3, width, stroke), 0f)
            }
        }
    }

    @Test fun invalidOrUnmeasuredKeysHaveNoGlass() {
        assertEquals(0f, PinKeyFrames.radius(0, 0, 1f), 0f)
        assertEquals(0f, PinKeyFrames.radius(-10, 92, 1f), 0f)
        assertEquals(0f, PinKeyFrames.radius(12, 1, 2f), 0f)
        assertEquals(0f, PinKeyFrames.radius(90, 92, Float.NaN), 0f)
        assertEquals(0f, PinKeyFrames.radius(99, 97, Float.POSITIVE_INFINITY), 0f)
    }

    @Test fun entranceHasNoPressFlashAndMatchesMeasuredScale() {
        for (native in listOf(true, false)) {
            assertEquals(0f, PinKeyFrames.entrance(0f, native).light, 0f)
            val pose = PinKeyFrames.entrance(.33f, native)
            assertEquals(0f, pose.light, 0f)
            assertEquals(1.16f, PinKeyFrames.entrance(117f / 610f, native).scale, .001f)
            assertEquals(-.217f, PinKeyFrames.entrance(117f / 610f, native).shift, .001f)
            assertEquals(pose, PinKeyFrames.contact(pose, true, 0f))
            assertEquals(0f, PinKeyFrames.entrance(1f, native).light, 0f)
        }
    }
}
