package com.backbar.crystal.charging

import org.junit.Assert.*
import org.junit.Test

class EclipseMotionTest {
    @Test fun connectionNotLevelChangeTriggers() {
        val p = PlugEvents()
        assertFalse(p.connected(true))
        assertFalse(p.connected(true))
        assertFalse(p.connected(false))
        assertTrue(p.connected(true))
        assertFalse(p.connected(true))
        assertFalse(p.connected(false))
        assertTrue(p.connected(true))
    }
    @Test fun startsAndEndsFullyTransparent() {
        for (t in listOf(-1f, 0f, .15f, 5.86f, 6f, 8f, Float.NaN)) {
            assertEquals(0f, EclipseMotion.envelope(t), 0f)
        }
        assertEquals(1f, EclipseMotion.envelope(3f),0f)
        for (i in 0..720) {
            val t = i/120f
            assertTrue(EclipseMotion.envelope(t) in 0f..1f)
            if (EclipseMotion.envelope(t) == 0f) {
                assertEquals(0f,EclipseMotion.radius(t),0f)
                assertEquals(0f,EclipseMotion.opacity(t),0f)
            }
        }
    }
    @Test fun readings() {
        assertEquals(68, EclipseMotion.level(34,50))
        assertNull(EclipseMotion.level(-1,100))
        assertNull(EclipseMotion.level(1,0))
        assertEquals(100,EclipseMotion.level(100,100))
    }
    @Test fun matchesReference() {
        assertEquals(0f,EclipseMotion.radius(1f),.001f)
        assertEquals(175.34f,EclipseMotion.radius(3f),.3f)
        assertEquals(244.8f,EclipseMotion.sweep(3f,68),.01f)
        assertEquals(360f,EclipseMotion.sweep(3f,100),.01f)
        assertEquals(1f,EclipseMotion.opacity(3f),.001f)
        assertEquals(0f,EclipseMotion.opacity(5f),.001f)
        assertEquals(0f,EclipseMotion.radius(5.2f),.001f)
    }
}
