package com.backbar.crystal.xposed.navbar

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeSheetGeometryTest {
    @Test fun fullHeightPreservesLargeRoundedCornersDuringSwipe() {
        val r = SwipeSheetGeometry.radius(1080f,2340f,3f,0f)
        assertEquals(162f,r,0f)
        assertEquals(162f,SwipeSheetGeometry.radius(1080f,2340f,3f,80f),0f)
        assertEquals(180f,SwipeSheetGeometry.radius(1080f,2340f,3f,180f),0f)
        assertEquals(1030f,SwipeSheetGeometry.bottom(1000f,2340f,3f),0f)
        assertEquals(2340f,SwipeSheetGeometry.bottom(2330f,2340f,3f),0f)
        assertEquals(0f,SwipeSheetGeometry.bottom(-100f,2340f,3f),0f)
    }
}
