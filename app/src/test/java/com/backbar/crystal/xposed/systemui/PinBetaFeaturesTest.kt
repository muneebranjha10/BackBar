package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.BuildConfig
import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class PinBetaFeaturesTest {
    @Test fun obsoleteSettingsCannotReachSystemUi() {
        val retired = setOf("glass_center_v1", "lock_deck_v73", "ios_notification_center",
            "stack_notifications", "crystal_lockscreen_cards", "notifications", "heads_up",
            "lockscreen_notifications", "ios_lockscreen_gestures", "liquid_pin_design")
        val synced = com.backbar.crystal.data.mapper.SyncedPrefKeys.all
        assertTrue(retired.intersect(synced).isEmpty())
        assertTrue(PrefKeys.PIN_KEY_MOTION in synced)
    }

    @Test fun homeSlideIsUnavailableAndAbsentFromEnabledDefaults() {
        assertFalse(BuildConfig.HOME_SLIDE_AVAILABLE)
        assertFalse(GlassPrefMapper.default(GlassToggle.HOME_COVER_GLASS))
        assertNotEquals(true, RecommendedGlassPreset.values()[PrefKeys.HOME_COVER_GLASS])
    }

    @Test fun lockAndUnlockOptionsAreIndependentOfHomeSlide() {
        val keys = listOf(GlassToggle.HOME_COVER_GLASS,
            GlassToggle.FLUID_UNLOCK, GlassToggle.PIN_KEY_MOTION, GlassToggle.FACE_UNLOCK_MOTION)
        assertEquals(keys.size, keys.map { GlassPrefMapper.key(it) }.distinct().size)
    }
}
