package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class PillTouchEventsTest {
    @Test fun nestedSourcesDoNotRestartOrReleaseTwice() {
        val events = PillTouchEvents()
        assertTrue(events.accept(10,10,0,1))
        assertFalse(events.accept(10,10,0,1))
        assertTrue(events.accept(10,15,2,1))
        assertFalse(events.accept(10,15,2,1))
        assertTrue(events.accept(10,20,1,1))
        assertFalse(events.accept(10,20,1,1))
        assertTrue(events.accept(30,30,0,1))
        assertFalse(events.accept(10,20,1,1))
    }
}
