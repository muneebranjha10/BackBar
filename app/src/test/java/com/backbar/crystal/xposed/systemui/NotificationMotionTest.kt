package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class NotificationMotionTest {
    @Test fun entryStartsAndSettlesExactly() {
        for (horizontal in listOf(true,false)) {
            assertEquals(.72f,NotificationMotion.scale(0f,.72f,true,horizontal),.0001f)
            assertEquals(1f,NotificationMotion.scale(1f,.72f,true,horizontal),.0001f)
            for (i in 0..100) assertTrue(NotificationMotion.scale(i/100f,.72f,true,horizontal) in .72f..1.036f)
        }
    }
    @Test fun reversalStartsFromCurrentScale() {
        val current = NotificationMotion.scale(.35f,.72f,true,true)
        assertEquals(current,NotificationMotion.scale(0f,current,false,true),.0001f)
        assertEquals(.90f,NotificationMotion.scale(1f,current,false,true),.0001f)
    }
    @Test fun curveDoesNotJumpAtOvershoot() {
        assertEquals(NotificationMotion.scale(.7199f,.72f,true,true),
            NotificationMotion.scale(.7201f,.72f,true,true),.001f)
    }
}
