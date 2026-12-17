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
