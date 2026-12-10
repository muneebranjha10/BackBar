package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class JellySliderSpringTest {
    @Test fun releaseSettlesAfterRapidDrag() {
        val s=JellySliderSpring()
        for(i in 0..20)s.update(i/20f,true,i*8L,true)
        assertTrue(s.press>.5f)
        for(i in 21..180)s.update(1f,false,i*8L,true)
        assertEquals(0f,s.press,.005f)
        assertFalse(s.moving)
    }
    @Test fun invalidValueAndReducedMotionReset() {
        val s=JellySliderSpring()
        s.update(.2f,true,0L,true)
        s.update(Float.NaN,true,8L,true)
        assertEquals(0f,s.press,0f)
        assertFalse(s.moving)
        s.update(.8f,true,16L,false)
        assertEquals(0f,s.velocity,0f)
        assertFalse(s.moving)
    }
    @Test fun boundedAndStableAfterFrameGap() {
        val s=JellySliderSpring()
        for(i in 0..100) {
            s.update(if(i%2==0)0f else 1f,i%3==0,i*8L,true)
            assertTrue(s.press in 0f..1.12f)
            assertTrue(s.velocity in -.3f.. .3f)
        }
        s.update(.4f,false,10000L,true)
        assertEquals(0f,s.press,0f)
        assertFalse(s.moving)
    }
}
