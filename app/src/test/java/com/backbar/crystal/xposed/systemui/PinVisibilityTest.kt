package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class PinVisibilityTest {
    @Test fun lowOpticalReaderDoesNotReceiveRelocatedFooter() {
        val height = 2340
        val top = 1990
        val density = 450f / 160f
        for (sensor in listOf(top,null)) for (active in listOf(true,null)) {
            val footer = PinLegibility.footerTop(1790,2060,true,active,sensor)
            assertEquals(1790,footer)
            val limit = PinLegibility.keypadLimit("SM-A366B",true,active,height,footer,sensor)
            val grid = PinLayoutSpec.create(1080,height,density,limit,ios=true)!!
            assertTrue(grid.bottom < footer && grid.bottom < top)
            assertTrue(grid.diameter >= 48*density)
        }
        val lowered = PinLegibility.footerTop(1790,2060,true,false,null)
        assertEquals(2060,lowered)
        val grid = PinLayoutSpec.create(1080,height,density,lowered,true,true)!!
        assertEquals(1846,grid.y(3))
    }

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

    @Test fun preserveUpperArtworkAndLargeOrUnmeasuredSurfaces() {
        assertTrue(PinLegibility.lowerIcon(1850, 152, 2340))
        assertFalse(PinLegibility.lowerIcon(130, 152, 2340))
        assertFalse(PinLegibility.lowerIcon(1850, 0, 2340))
        assertFalse(PinLegibility.lowerIcon(1850, 1000, 2340))
        assertFalse(PinLegibility.lowerIcon(2500, 130, 2340))
    }
}
