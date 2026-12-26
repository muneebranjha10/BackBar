package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class PinFooterTest {
    @Test fun previewCentersOnS23() {
        val p = PinFooterGeometry.place(1080, 12, 1068, 320, 220, false, false)!!
        assertEquals(198, p.emergency + 160)
        assertEquals(901, p.cancel + 110)
        assertEquals(129, PinFooterGeometry.drop(2340, 2000, 210))
        assertEquals(30, PinFooterGeometry.drop(2340, 2000, 30))
    }
    @Test fun recoveryAndCrowdedRowStayNative() {
        assertNull(PinFooterGeometry.place(1080, 0, 1080, 330, 200, true, false))
        assertNull(PinFooterGeometry.place(1080, 110, 970, 500, 300, false, false))
        assertEquals(0, PinFooterGeometry.drop(2340, 2200, -40))
    }
    @Test fun actionsDoNotCrossCenter() {
        for (rtl in listOf(true, false)) for (w in listOf(720, 1080, 1440)) {
            val p = PinFooterGeometry.place(w, 16, w-16, w/3, w/5, false, rtl)!!
            assertEquals(rtl, p.emergency > p.cancel)
            assertTrue(p.emergency >= 16 && p.emergency + w/3 <= w-16)
            assertTrue(p.cancel >= 16 && p.cancel + w/5 <= w-16)
        }
    }
}