package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class PillSwipeMotionTest {
    @Test fun bottomOnly() {
        assertTrue(PillSwipeMotion.startsAtBottom(2300f, 2340f, 3f))
        assertFalse(PillSwipeMotion.startsAtBottom(1200f, 2340f, 3f))
        assertFalse(PillSwipeMotion.startsAtBottom(2400f, 2340f, 3f))
    }
    @Test fun directFingerTravelAndBounds() {
        assertEquals(240f, PillSwipeMotion.travel(-240f, 2300f), 0f)
        assertEquals(100f, PillSwipeMotion.travel(-100f, 2300f), 0f)
        assertEquals(0f, PillSwipeMotion.travel(30f, 2300f), 0f)
        assertEquals(2300f, PillSwipeMotion.travel(-4000f, 2300f), 0f)
        assertEquals(0f, PillSwipeMotion.travel(Float.NaN, 2300f), 0f)
    }
    @Test fun releaseDirectionAndThreshold() {
        assertTrue(PillSwipeMotion.isUpwardRelease(10f,-200f,3f,24f))
        assertFalse(PillSwipeMotion.isUpwardRelease(200f,-130f,3f,24f))
        assertFalse(PillSwipeMotion.isUpwardRelease(0f,-30f,3f,24f))
    }
}
