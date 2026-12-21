package com.backbar.crystal.ui.components.liquid

import org.junit.Assert.assertEquals
import org.junit.Test

class GlasmioGeometryTest {
    @Test fun nativeTrackMatchesGlasmio017() {
        assertEquals(63f, ToggleSpec.TRACK_W, 0f)
        assertEquals(28f, ToggleSpec.TRACK_H, 0f)
        assertEquals(37f, ToggleSpec.THUMB_W, 0f)
        assertEquals(24f, ToggleSpec.THUMB_H, 0f)
        assertEquals(22f, ToggleSpec.TRAVEL, 0f)
        assertEquals(2f, ToggleSpec.PADDING, 0f)
        assertEquals(1.5f, ToggleSpec.PRESS_SCALE, 0f)
    }

    @Test fun switchColorsFollowHostAppearance() {
        assertEquals(0xFF59595E.toInt(), ToggleSpec.trackOff(true))
        assertEquals(0xFFC5C5C7.toInt(), ToggleSpec.trackOff(false))
        assertEquals(0xFF30D158.toInt(), ToggleSpec.trackOn(true, true))
        assertEquals(0xFF34C759.toInt(), ToggleSpec.trackOn(false, true))
        assertEquals(ToggleSpec.BLUE_ON, ToggleSpec.trackOn(false, false))
    }

    @Test fun mirroredThumbKeepsEqualEndInsets() {
        for (scale in listOf(.5f, 1f, 1.5f, 2.625f, 3f, 4f)) {
            for (step in 0..100) {
                val x = step / 100f
                val left = (ToggleSpec.PADDING + x * ToggleSpec.TRAVEL) * scale
                val mirrored = (ToggleSpec.PADDING + (1f - x) * ToggleSpec.TRAVEL) * scale
                assertEquals(ToggleSpec.TRACK_W * scale,
                    left + mirrored + ToggleSpec.THUMB_W * scale, .0001f)
            }
        }
    }
}
