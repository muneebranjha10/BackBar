package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class PinKeyFramesTest {
    @Test fun isolatedOptInIsSyncedAndNotResetByPreset() {
        assertFalse(GlassPrefMapper.default(GlassToggle.PIN_KEY_MOTION))
        assertEquals(PrefKeys.PIN_KEY_MOTION, GlassPrefMapper.key(GlassToggle.PIN_KEY_MOTION))
        assertNotEquals(PrefKeys.CRYSTAL_PIN_SURFACES, PrefKeys.PIN_KEY_MOTION)
        assertTrue(PrefKeys.PIN_KEY_MOTION in SyncedPrefKeys.all)
        assertFalse(RecommendedGlassPreset.values().containsKey(PrefKeys.PIN_KEY_MOTION))
    }

    @Test fun riseOvershootThenRest() {
        assertEquals(0L, PinKeyFrames.stagger(0f))
        assertEquals(45L, PinKeyFrames.stagger(1f))
        assertTrue(PinKeyFrames.entrance(0f).shift > 0f)
        assertTrue(PinKeyFrames.entrance(.30f).shift < -.1f)
        assertTrue(PinKeyFrames.entrance(.30f).scale > 1f)
        assertEquals(PinKeyFrames.rest, PinKeyFrames.entrance(1f))
    }

    @Test fun heldKeyGrowsLightsAndSpringsBack() {
        val hold = PinKeyFrames.contact(PinKeyFrames.rest, true, 1f)
        assertEquals(1.18f, hold.scale, .001f)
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
}
