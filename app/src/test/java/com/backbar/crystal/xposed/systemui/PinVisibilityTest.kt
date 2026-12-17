package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class PinVisibilityTest {
    @Test fun cellsAreSquareEvenWhenTheOldLabelWasTooNarrow() {
        assertEquals(162, PinLegibility.cell(203, 203))
        assertEquals(144, PinLegibility.cell(180, 203))
        assertEquals(0, PinLegibility.cell(-1, 160))
        assertTrue(PinLegibility.fits(162, 53f, 112, -64, 1))
    }

    @Test fun rejectBlankAndClippedLabels() {
        for (width in listOf(0f, -1f, 165f, Float.NaN, Float.POSITIVE_INFINITY))
            assertFalse(PinLegibility.fits(162, width, 112, -64, 1))
        assertFalse(PinLegibility.fits(162, 53f, 29, -64, 1))
        assertFalse(PinLegibility.fits(162, 53f, 161, -64, 5))
        assertFalse(PinLegibility.fits(162, 53f, 110, 0, 0))
    }

    @Test fun reserveLowerScreenOnS23WithAnExternalFingerprintWindow() {
        val safe = PinLegibility.limit("SM-S911B", true, 2340, 2110)
        assertEquals(1713, safe)
        val grid = PinLayoutSpec.create(1080, 2340, 3f, safe)!!
        assertTrue(grid.bottom + grid.diameter * .17f <= safe)
        assertTrue(grid.inputTop > grid.dotsY)
        assertTrue(grid.diameter >= 48 * 3)
        for (i in 0..2) assertTrue(grid.top(i+1) - grid.top(i) >= 1.11f * grid.diameter)
    }

    @Test fun respectCloserMeasuredSensorsAndOtherPhoneLayouts() {
        assertEquals(1680, PinLegibility.limit("SM-S911U1", true, 2340, 1680))
        assertEquals(2110, PinLegibility.limit("SM-S911B", false, 2340, 2110))
        assertEquals(2110, PinLegibility.limit("another device", true, 2340, 2110))
    }

    @Test fun enrollmentControlsReferencePlacementWithoutDroppingUnknownSensorSafety() {
        assertFalse(PinLegibility.reserveFingerprint(false, null))
        assertFalse(PinLegibility.reserveFingerprint(true, false))
        assertTrue(PinLegibility.reserveFingerprint(true, true))
        assertTrue(PinLegibility.reserveFingerprint(true, null))
        val lower = PinLegibility.limit("SM-S911B", PinLegibility.reserveFingerprint(true, false), 2340, 2110)
        val upper = PinLegibility.limit("SM-S911B", PinLegibility.reserveFingerprint(true, true), 2340, 2110)
        val reference = PinLayoutSpec.create(1080, 2340, 3f, lower)!!
        val reserved = PinLayoutSpec.create(1080, 2340, 3f, upper)!!
        assertEquals(1846, reference.y(3))
        assertTrue(reference.y(3) > reserved.y(3))
        assertTrue(reserved.bottom < upper)
    }

    @Test fun noFingerprintUsesRelocatedFooterInsteadOfOldRaisedFooter() {
        val old = 1820
        val lower = PinLegibility.footerTop(old, 150, 2340, 1895, 2340, false)
        assertEquals(2108, lower)
        val plan = PinLayoutSpec.create(1080, 2340, 3f, lower)!!
        assertEquals(listOf(1090, 1342, 1594, 1846), List(4) { plan.y(it) })
        assertEquals(0, plan.lift)
        assertEquals(old, PinLegibility.footerTop(old, 150, 2340, 1895, 2340, true))
        assertEquals(old, PinLegibility.footerTop(old, 150, 2340, null, 2340, false))
        assertEquals(1950, PinLegibility.footerTop(old, 150, 2100, 1895, 2340, false))
    }

    @Test fun nativeFingerprintOptionRestoresReferenceWhenServiceIsUnavailable() {
        val noFingerprint = PinLegibility.fingerprintForLayout(null, false, null)
        assertEquals(false, noFingerprint)
        assertEquals(false, PinLegibility.fingerprintForLayout(false, true, false))
        assertEquals(true, PinLegibility.fingerprintForLayout(true, true, false))
        assertNull(PinLegibility.fingerprintForLayout(null, null, false))
        assertNull(PinLegibility.fingerprintForLayout(null, null, null))
        assertEquals(true, PinLegibility.fingerprintForLayout(null, null, true))
        val reserve = PinLegibility.reserveFingerprint(true, noFingerprint)
        val footer = PinLegibility.footerTop(1820, 150, 2340, 1895, 2340, reserve)
        val layout = PinLayoutSpec.create(1080, 2340, 3f,
            PinLegibility.limit("SM-S911B", reserve, 2340, footer))!!
        assertEquals(0, layout.lift)
        assertEquals(listOf(1090, 1342, 1594, 1846), List(4) { layout.y(it) })
    }

    @Test fun preserveUpperArtworkAndLargeOrUnmeasuredSurfaces() {
        assertTrue(PinLegibility.lowerIcon(1850, 152, 2340))
        assertFalse(PinLegibility.lowerIcon(130, 152, 2340))
        assertFalse(PinLegibility.lowerIcon(1850, 0, 2340))
        assertFalse(PinLegibility.lowerIcon(1850, 1000, 2340))
        assertFalse(PinLegibility.lowerIcon(2500, 130, 2340))
    }
}
