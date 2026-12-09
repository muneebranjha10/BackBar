package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class NotificationMaterialTest {
    @Test fun tintControlIsMonotonicAndClamped() {
        for (dark in listOf(true,false)) {
            val lo = NotificationMaterial.tint(dark,0f) ushr 24
            val mid = NotificationMaterial.tint(dark,.55f) ushr 24
            val hi = NotificationMaterial.tint(dark,1f) ushr 24
            assertTrue(lo < mid && mid < hi)
            assertEquals(lo,NotificationMaterial.tint(dark,-1f) ushr 24)
            assertEquals(hi,NotificationMaterial.tint(dark,2f) ushr 24)
            assertEquals(mid,NotificationMaterial.tint(dark,Float.NaN) ushr 24)
        }
    }
}
