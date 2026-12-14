package com.backbar.crystal.xposed.navbar

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyguardSwipeGeometryTest {
    @Test fun clockTracksSwipeWithoutDoubleNativeMotion() {
        assertEquals(-200f, KeyguardSwipeGeometry.correction(500f,500f,200f),0f)
        assertEquals(-80f, KeyguardSwipeGeometry.correction(500f,380f,200f),0f)
        assertEquals(0f, KeyguardSwipeGeometry.correction(500f,300f,200f),0f)
        assertEquals(0f, KeyguardSwipeGeometry.correction(500f,250f,200f),0f)
        assertEquals(0f, KeyguardSwipeGeometry.correction(500f,500f,0f),0f)
    }
}
