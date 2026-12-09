package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test
import com.backbar.crystal.xposed.launcher.RecentsBlur

class Beta19MotionTest {
    @Test fun nativeSliderSettlesAndReleases() {
        val m=TorchThumbMotion()
        repeat(120){m.update(.3f,true,16L*(it+1))}
        assertEquals(1f,m.press,.002f)
        assertEquals(1.5f,m.scaleX,.002f)
        repeat(120){m.update(.3f,false,2000L+16L*it)}
        assertEquals(0f,m.press,.002f)
        assertEquals(1f,m.scaleY,.002f)
    }
    @Test fun nativeBlurIsBoundedAndZeroStaysZero() {
        assertEquals(0,RecentsBlur.radius(0))
        assertEquals(108,RecentsBlur.radius(80))
        assertEquals(180,RecentsBlur.radius(160))
        assertEquals(220,RecentsBlur.radius(220))
    }
}
