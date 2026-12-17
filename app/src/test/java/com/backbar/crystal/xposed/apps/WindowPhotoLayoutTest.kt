package com.backbar.crystal.xposed.apps

import org.junit.Assert.*
import org.junit.Test

class WindowPhotoLayoutTest {
    @Test fun noUncoveredPixelsAtTopSidesOrBottom() {
        for ((sw,sh) in listOf(4000 to 2000,720 to 1280,200 to 200,1024 to 4200,1080 to 2340))
            for ((w,h) in listOf(709 to 1536,945 to 2048,1080 to 2340,2340 to 1080,526 to 856)) {
                val p = WindowPhotoLayout.create(sw,sh,w,h)
                assertTrue(p.left <= 0 && p.top <= 0 && p.right >= w && p.bottom >= h)
                assertTrue(kotlin.math.abs(p.left + p.right - w) <= 1)
                assertTrue(kotlin.math.abs(p.top + p.bottom - h) <= 1)
            }
    }

    @Test fun dashboardAndMovingHeaderUseExactlyTheSamePhotoPoint() {
        val p = WindowPhotoLayout.create(1600,900,709,1536)
        for (dy in -200..200) {
            for ((left,top) in listOf(0 to 0,0 to dy,19 to 187+dy,0 to 1400,12 to 210)) {
                assertEquals(p.left,p.localX(p.left,left)+left)
                assertEquals(p.top,p.localY(p.top,top)+top)
                assertEquals(p.bottom,p.localY(p.bottom,top)+top)
                assertEquals(p.right,p.localX(p.right,left)+left)
            }
        }
    }

    @Test fun stripsFollowThePhotoButFloatingControlsStayNative() {
        assertTrue(WindowPhotoLayout.edgeBand(709,187,0,709,1536,187,false))
        assertTrue(WindowPhotoLayout.edgeBand(709,46,1490,709,1536,187,false))
        assertTrue(WindowPhotoLayout.edgeBand(709,174,-90,709,1536,187,false))
        assertFalse(WindowPhotoLayout.edgeBand(467,95,1389,709,1536,187,false))
        assertFalse(WindowPhotoLayout.edgeBand(709,187,0,709,1536,187,true))
        assertFalse(WindowPhotoLayout.edgeBand(709,36,711,709,1536,187,false))
        assertFalse(WindowPhotoLayout.edgeBand(709,1536,0,709,1536,187,false))
    }

    @Test fun gapsInTheMenuAreNotRoundedCards() {
        for (d in listOf(1.75f,2f,2.25f,2.625f,3f)) {
            assertFalse(PhotoSection.row(37,d,true))
            assertTrue(PhotoSection.row((d*52).toInt(),d,true))
        }
    }
}
