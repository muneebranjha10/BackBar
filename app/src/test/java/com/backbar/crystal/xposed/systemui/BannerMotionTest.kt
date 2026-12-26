package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class BannerMotionTest {
    @Test fun suppressRepeatedAnimationUntilQuiet() {
        val gate = BannerMotion()
        assertTrue(gate.start(0L))
        for (i in 1L..10000L) assertFalse(gate.start(i * 75L))
        assertTrue(gate.start(750460L))
        assertFalse(gate.start(-1L))
    }

    @Test fun boundedAtAllRefreshRates() {
        for (style in 0..3) for (hz in listOf(30,60,90,120,144)) {
            for (frame in 0..hz) {
                val width = BannerMotion.width(style, frame*1000f/hz/BannerMotion.DURATION)
                assertTrue(width in .2f..1.11f)
            }
            assertEquals(1f,BannerMotion.width(style,1f),0f)
            assertEquals(1f,BannerMotion.width(style,Float.NaN),0f)
        }
    }

    @Test fun preservePrivateGroupedAndEditingControls() {
        for (i in 0..31) {
            val flags = List(5) { i and (1 shl it) != 0 }
            assertEquals(i == 17, BannerMotion.canExpand(flags[0],flags[1],flags[2],flags[3],flags[4]))
        }
    }
}
