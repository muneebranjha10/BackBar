package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class AppShadeMotionTest {
    @Test fun routeNeverDependsOnLauncherReceiver() {
        assertTrue(AppShadeMotion.eligible(true,true,false,true,true,true,false))
        assertFalse(AppShadeMotion.eligible(true,false,false,true,true,true,false))
        assertFalse(AppShadeMotion.eligible(true,true,true,true,true,true,false))
        assertFalse(AppShadeMotion.eligible(true,true,false,true,true,false,false))
        assertFalse(AppShadeMotion.eligible(true,true,false,true,true,true,true))
    }
    @Test fun nativeFractionControlsBothDirections() {
        assertEquals(600f,AppShadeMotion.bottom(.25f,2400f),0f)
        assertEquals(1800f,AppShadeMotion.bottom(.75f,2400f),0f)
        assertEquals(0f,AppShadeMotion.rimAlpha(0f),0f)
        assertEquals(0f,AppShadeMotion.rimAlpha(1f),0f)
        assertEquals(1f,AppShadeMotion.rimAlpha(.5f),0f)
        assertEquals(20f,AppShadeMotion.radius(1080f,40f,3f),0f)
    }
}
