package com.backbar.crystal.xposed.systemui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinBackgroundTest {
    @Test fun wallpaperLiftIsBoundedAndSettles() {
        var previous = 56
        for (age in -20L..400L) {
            val alpha = PinBackgroundPolicy.shadeAlpha(age)
            assertTrue(alpha in 42..previous)
            previous = alpha
        }
        assertTrue(PinBackgroundPolicy.shadeAlpha(0) == 56)
        assertTrue(PinBackgroundPolicy.shadeAlpha(260) == 42)
        assertTrue(PinBackgroundPolicy.shadeAlpha(Long.MAX_VALUE) == 42)
    }

    @Test fun tintOnlyTheVisibleFullSizeIosHost() {
        assertTrue(PinBackgroundPolicy.dim(true,true,true,true))
        assertFalse(PinBackgroundPolicy.dim(false,true,true,true))
        assertFalse(PinBackgroundPolicy.dim(true,false,true,true))
        assertFalse(PinBackgroundPolicy.dim(true,true,false,true))
        assertFalse(PinBackgroundPolicy.dim(true,true,true,false))
    }

    @Test fun onlyActivePinWindowLosesBlur() {
        for (request in listOf(.01f, .5f, 1f)) {
            assertTrue(PinBackgroundPolicy.window(true, true, request))
            assertFalse(PinBackgroundPolicy.window(false, true, request))
            assertFalse(PinBackgroundPolicy.window(true, false, request))
        }
        for (request in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY))
            assertFalse(PinBackgroundPolicy.window(true, true, request))
    }

    @Test fun neverMaskQuickPanelOrAnotherDisplay() {
        for (kind in listOf("QUICK_PANEL", null, "OTHER"))
            assertFalse(PinBackgroundPolicy.capture(true, true, true, kind))
        assertTrue(PinBackgroundPolicy.capture(true, true, true, "BOUNCER"))
        assertFalse(PinBackgroundPolicy.capture(false, true, true, "BOUNCER"))
        assertFalse(PinBackgroundPolicy.capture(true, false, true, "BOUNCER"))
        assertFalse(PinBackgroundPolicy.capture(true, true, false, "BOUNCER"))
    }
}
