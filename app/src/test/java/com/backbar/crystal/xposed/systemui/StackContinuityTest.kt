package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import com.backbar.crystal.xposed.notifications.StackGeometry
import org.junit.Test

class StackContinuityTest {
    @Test fun wakePreservesNativeRowsWhileClockAndWallpaperSettle() {
        val open = StackPresentation.fraction(StackPresentation.OPEN_ON_WAKE)
        assertEquals(1f, open, 0f)
        for (frame in 0..120) {
            var top = 630.33f + frame * .187f
            var previous = 0f
            for ((i, h) in listOf(196, 209, 250).withIndex()) {
                val y = StackGeometry.top(i,196f,h.toFloat(),1400f,top,3f,open)
                assertEquals(top, y, 0f)
                assertEquals(0, StackGeometry.reveal(i,y,previous,h))
                assertEquals(1f, StackGeometry.scale(i,open), 0f)
                previous = top + h
                top = previous + 12.5f
            }
        }
    }

    @Test fun groupsBelongToSamsungAndOnlyExplicitFoldShowsPeeks() {
        assertFalse(StackPresentation.independent(true,false,false))
        assertFalse(StackPresentation.independent(false,true,false))
        assertFalse(StackPresentation.independent(false,true,true))
        assertFalse(StackPresentation.independent(false,false,true))
        assertTrue(StackPresentation.independent(false,false,false))
        val closed = StackPresentation.fraction(false)
        val y = StackGeometry.top(1,205f,170f,1320f,620f,3f,closed)
        assertEquals(21, 170 - StackGeometry.reveal(1,y,1525f,170))
        for (i in 0..8) for (step in 0..100)
            assertEquals(1f,StackGeometry.scale(i,step/100f),0f)
    }

    @Test fun overflowStaysBelowBothCardsAndAboveSensor() {
        val native = 1590f
        val reserve = StackContinuity.reserve(1568f, native, 72, 3f)
        assertEquals(94, reserve)
        val p = StackPlacement.fit(2340, 0, 2340-reserve, 1802-reserve, 1110f, 210, 1568f, 2, null, 3f)!!
        for (frame in 0..120) {
            val bottom = StackArrival.mix(1568f, p.bottom, frame/120f)
            val top = native + StackContinuity.shift(bottom, native, 72, 1802f, 3f)
            assertTrue(top >= bottom + 15f && top + 72 <= 1802f)
        }
    }

    @Test fun invalidOrUnrelatedShelfStaysNative() {
        assertEquals(0, StackContinuity.reserve(800f, 500f, 75, 3f))
        assertEquals(0, StackContinuity.reserve(800f, Float.NaN, 75, 3f))
        assertEquals(0f, StackContinuity.shift(1700f, 1750f, 60, 1802f, 3f), 0f)
    }

    @Test fun bevelMatchesNativeCapsuleAndHandlesMissingRadii() {
        assertEquals(104f, StackContinuity.radius(1000, 208, floatArrayOf(180f), 69f), 0f)
        assertEquals(82f, StackContinuity.radius(1000, 208, floatArrayOf(82f), 69f), 0f)
        assertEquals(69f, StackContinuity.radius(1000, 208, null, 69f), 0f)
    }

    @Test fun animateDelayedFirstFoldAndMembershipChangesOnlyWhenIdle() {
        assertTrue(StackContinuity.animate(0, 2, false, true))
        assertTrue(StackContinuity.animate(2, 3, true, true))
        assertTrue(StackContinuity.animate(3, 2, true, true))
        assertFalse(StackContinuity.animate(2, 2, true, true))
        assertFalse(StackContinuity.animate(2, 3, true, false))
    }
}
