package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.domain.model.GlobalGlassTint
import org.junit.Assert.*
import org.junit.Test

class BetaStabilityTest {
    @Test fun glasmioLiftAndReleaseAcrossRefreshRates() {
        for (hz in listOf(60, 90, 120, 144)) {
            val spring = NativeToggleSpring(false)
            repeat(hz * 2) { frame ->
                spring.update(false, true, false, 0f, 1000L + frame * 1000L / hz, true)
            }
            val lifted = spring.sample()
            assertEquals(58f, 37f * lifted.scaleX, .04f)
            assertEquals(38.333333f, 24f * lifted.scaleY, .04f)
            repeat(hz * 2) { frame ->
                spring.update(true, false, false, 1f, 3000L + frame * 1000L / hz, true)
            }
            assertFalse(spring.moving())
            assertEquals(1f, spring.sample().value, 0f)
            assertEquals(0f, spring.sample().pressProgress, 0f)
        }
    }

    @Test fun rapidTapsSettleAtNativeState() {
        val spring = NativeToggleSpring(false)
        var now = 1000L
        repeat(30) { i ->
            spring.update(i % 2 == 0, true, false, 0f, now, true)
            now += 8
            spring.update(i % 2 == 0, false, false, 0f, now, true)
            now += 8
        }
        repeat(240) {
            spring.update(false,false,false,0f,now,true)
            now += 8
        }
        val s = spring.sample()
        assertEquals(0f,s.value,.001f)
        assertEquals(0f,s.pressProgress,.001f)
        assertEquals(1f,s.scaleX,.002f)
        assertEquals(1f,s.scaleY,.002f)
        assertFalse(spring.moving())
    }

    @Test fun cancelledDragReturnsToCheckedState() {
        val spring = NativeToggleSpring(true)
        var now = 1000L
        repeat(20) {
            spring.update(true,true,true,.2f,now,true)
            now += 16
        }
        repeat(160) {
            spring.update(true,false,false,0f,now,true)
            now += 16
        }
        assertEquals(1f,spring.sample().value,.001f)
        assertEquals(0f,spring.sample().pressProgress,.001f)
        assertFalse(spring.moving())
    }

    @Test fun disabledMotionAndInvalidInputStayFinite() {
        val spring = NativeToggleSpring(false)
        spring.update(true,true,true,Float.NaN,1000L,false)
        assertEquals(1f,spring.sample().value,0f)
        assertEquals(0f,spring.sample().pressProgress,0f)
        assertFalse(spring.moving())
        spring.update(false,true,true,Float.POSITIVE_INFINITY,1016L,true)
        assertTrue(spring.sample().value.isFinite())
    }

    @Test fun tintClearAndBounds() {
        assertEquals(.25f,GlobalGlassTint.opacity(.25f,0f),.0001f)
        assertEquals(.6f,GlobalGlassTint.opacity(0f,1f),.0001f)
        assertEquals(.25f,GlobalGlassTint.opacity(.25f,Float.NaN),.0001f)
        assertEquals(0f,GlobalGlassTint.opacity(Float.NaN,Float.NaN),0f)
        assertEquals(1f,GlobalGlassTint.fraction(120f),0f)
    }
}
