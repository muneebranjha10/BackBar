package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class PillGeometryTest {
    @Test fun originalPortraitProportions() {
        val p = PillGeometry.calculate(1080, 1080, 80, false)!!
        assertEquals(378f, p.right-p.left, 0f)
        assertEquals(14f, p.bottom-p.top, 0f)
        assertEquals(540f, (p.left+p.right)/2f, 0f)
    }
    @Test fun fullPortraitLockscreenUsesBottomStrip() {
        val p = PillGeometry.calculateKeyguard(1080, 1080, 2340)!!
        assertEquals(378f, p.right - p.left, 0f)
        assertEquals(14f, p.bottom - p.top, 0f)
        assertEquals(2318f, p.bottom, 0f)
        assertEquals(540f, (p.left + p.right) / 2f, 0f)
        assertNull(PillGeometry.calculateKeyguard(1080, 0, 2340))
    }

    @Test fun landscapeAndConstrainedBounds() {
        val p = PillGeometry.calculate(1080, 320, 20, true)!!
        assertTrue(p.left >= 0f && p.top >= 0f && p.right <= 320f && p.bottom <= 20f)
        assertNull(PillGeometry.calculate(1080, 20, 80, true))
        assertNull(PillGeometry.calculate(0, 320, 20, false))
    }
}
