package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.notifications.StackGeometry
import org.junit.Assert.*
import org.junit.Test

class StackPlacementTest {
    @Test fun bottomEdgeIsSharedByFoldedAndOpenRows() {
        val placement = StackPlacement.fit(2416, 0, 2416, 2416, 540f, 203, 1197f, 3, null, 3f)!!
        assertEquals(1947.296f, placement.bottom, .01f)
        assertEquals(1648.296f, placement.front, .01f)
        assertEquals(750.296f, placement.offset, .01f)
        for (step in 0..20) {
            val last = StackGeometry.top(2, 203f, 185f, placement.front,
                1197f - 185f + placement.offset, 3f, step / 20f)
            assertEquals(placement.bottom, last + 185f, .01f)
        }
    }

    @Test fun addingARowKeepsTheBottomClearOfTheS23Sensor() {
        for (count in 2..5) {
            val last = 185f + count * 195f
            val p = StackPlacement.fit(2340, 320, 1800, 1713, 185f, 176, last, count, null, 3f)!!
            assertEquals(1713f, 320f + p.bottom, .01f)
            assertEquals(p.bottom, last + p.offset, .01f)
            assertEquals(p.bottom, p.front + 176 + minOf(count-1, 2)*48, .01f)
        }
    }

    @Test fun limitToHostAndNeverCoverAnUnrelatedRow() {
        val viewport = StackPlacement.fit(2416, 100, 1220, 2416, 150f, 210, 720f, 2, null, 3f)!!
        assertEquals(1220f, viewport.bottom, 0f)
        val separated = StackPlacement.fit(2416, 100, 2210, 2416, 150f, 210, 720f, 2, 820f, 3f)!!
        assertEquals(808f, separated.bottom, 0f)
    }

    @Test fun largeOpenListsAreNotPushedOutOfView() {
        val p = StackPlacement.fit(2340, 300, 2020, 1713, 0f, 220, 1710f, 7, null, 3f)!!
        assertEquals(0f, p.offset, 0f)
    }

    @Test fun leaveUnsafeAndSingleRowsAlone() {
        assertNull(StackPlacement.fit(2340, 320, 1800, 1713, 1280f, 200, 1710f, 2, null, 3f))
        assertNull(StackPlacement.fit(2340, 320, 1800, 1713, 100f, 200, 300f, 1, null, 3f))
        assertNull(StackPlacement.fit(2340, 320, 1800, 1713, Float.NaN, 200, 640f, 2, null, 3f))
        assertNull(StackPlacement.fit(2340, 320, 1800, 1713, 100f, 200, 640f, 2, null, 0f))
    }

    @Test fun temporaryBannersAboveAFoldedDeckDoNotUnfoldIt() {
        // The banner crosses a former card position at 550px. The folded
        // top edge is now at 1460px, well clear of that animation.
        for (y in 320..620 step 10)
            assertTrue(StackPlacement.separateBanner(true, y.toFloat(), 230, 1460f, 3f))
        assertFalse(StackPlacement.separateBanner(false, 620f, 230, 1460f, 3f))
        assertFalse(StackPlacement.separateBanner(true, 1220f, 230, 1460f, 3f))
        assertFalse(StackPlacement.separateBanner(true, 620f, 230, 0f, 3f))
        assertFalse(StackPlacement.separateBanner(true, Float.NaN, 230, 1460f, 3f))
    }

    @Test fun handleAnArrivalDuringMotionAndRecheckWhenItSettles() {
        assertTrue(StackPlacement.needsRebuild(2, 3, false, false, true))
        assertFalse(StackPlacement.needsRebuild(3, 3, false, true, true))
        assertTrue(StackPlacement.needsRebuild(3, 3, true, true, true))
        assertTrue(StackPlacement.needsRebuild(3, 3, false, true, false))
        assertFalse(StackPlacement.needsRebuild(3, 3, false, false, false))
        assertTrue(StackPlacement.needsRebuild(3, 2, false, false, true))
    }
}
