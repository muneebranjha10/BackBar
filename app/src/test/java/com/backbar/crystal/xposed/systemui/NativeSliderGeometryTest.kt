package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class NativeSliderGeometryTest {
    @Test fun lensDoesNotShiftNativeCenterAtEitherEndpoint() {
        for(cx in listOf(10f,150f,290f)) {
            val shape=NativeSliderGeometry.fit(cx,25f,300f,50f,1f,1f,.35f)!!
            assertTrue(cx-shape.width/2f>=0f)
            assertTrue(cx+shape.width/2f<=300f)
            assertTrue(25f-shape.height/2f>=0f)
        }
    }
    @Test fun impossibleOrInvalidGeometryFallsBack() {
        assertNull(NativeSliderGeometry.fit(Float.NaN,20f,300f,40f,1f,0f,0f))
        assertNull(NativeSliderGeometry.fit(-1f,20f,300f,40f,1f,0f,0f))
    }
}
