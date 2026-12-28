package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.systemui.CountPolicy.Mode.*
import com.backbar.crystal.xposed.systemui.CountPolicy.Path.*
import org.junit.Assert.*
import org.junit.Test

class CountPolicyTest {
    @Test fun oneGestureCrossesOnlyOneBoundary() {
        assertEquals(STACK_LIST,CountPolicy.path(LIST,1000f,true,false))
        assertEquals(COUNT_STACK,CountPolicy.path(STACK,1000f,true,false))
        assertEquals(COUNT_STACK,CountPolicy.path(COUNT,-1000f,true,false))
        assertEquals(STACK_LIST,CountPolicy.path(STACK,-1000f,true,false))
        assertEquals(PLATFORM,CountPolicy.path(COUNT,100f,true,false))
        assertEquals(PLATFORM,CountPolicy.path(LIST,-100f,true,false))
    }
    @Test fun singleCardAndScrolledLists() {
        assertEquals(COUNT_STACK,CountPolicy.path(STACK,120f,false,false))
        assertEquals(COUNT_STACK,CountPolicy.path(COUNT,-120f,false,false))
        assertEquals(PLATFORM,CountPolicy.path(STACK,-120f,false,false))
        assertEquals(PLATFORM,CountPolicy.path(LIST,120f,true,true))
        assertEquals(PLATFORM,CountPolicy.path(STACK,Float.NaN,true,false))
    }
    @Test fun exactTotalWithNoExtraSummaryOrFixedCap() {
        assertEquals("",CountPolicy.label(0))
        assertEquals("1 Notification",CountPolicy.label(1))
        val total = CountPolicy.contribution(0)+CountPolicy.contribution(14)+CountPolicy.contribution(4)
        assertEquals("19 Notifications",CountPolicy.label(total))
        assertEquals("124 Notifications",CountPolicy.label(124))
    }
    @Test fun dragTracksAtDifferentDensitiesAndRefreshRates() {
        for (d in listOf(1f,2.5f,3.5f)) for (rate in listOf(60,90,120)) {
            val collapse = CountPull(0f,d,8*d,0)
            val reveal = CountPull(1f,d,8*d,0)
            val frames = rate/2
            for (f in 1..frames) {
                val t = f.toFloat()/frames
                val dist = (8+105*t)*d
                val ms = 500L*f/frames
                assertEquals(t,collapse.move(0f,dist,ms),.001f)
                assertEquals(1f-t,reveal.move(0f,-dist,ms),.001f)
            }
            assertTrue(collapse.finish(false,false))
            assertFalse(reveal.finish(false,false))
        }
    }
    @Test fun tapAndCancelledOrReversedDrag() {
        assertFalse(CountPull(1f,3f,24f,0L).finish(false,true))
        val c = CountPull(0f,3f,24f,0L)
        c.move(0f,285f,180L)
        assertFalse(c.finish(true,false))
        c.move(0f,30f,350L)
        assertFalse(c.finish(false,false))
        val back = CountPull(1f,3f,24f,0L)
        back.move(0f,-320f,300L)
        assertTrue(back.finish(true,false))
    }
    @Test fun flickAndRest() {
        val c = CountPull(0f,3f,24f,0)
        c.move(0f,112f,32)
        assertTrue(c.finish(false,false))
        c.move(0f,112f,250)
        assertFalse(c.finish(false,false))
    }
    @Test fun pinchAndSpreadUseVerticalIntervals() {
        assertEquals(COUNT_STACK,CountPolicy.path(STACK,CountPolicy.pinch(310f,160f),true,false))
        assertEquals(STACK_LIST,CountPolicy.path(STACK,CountPolicy.pinch(160f,310f),true,false))
        assertEquals(PLATFORM,CountPolicy.path(LIST,CountPolicy.pinch(Float.NaN,160f),true,false))
    }
    @Test fun avoidsSensorAndNavigationArea() {
        assertTrue(CountPolicy.center(2340,3f,90,null)!! < 2340-90-72)
        assertEquals(1640f,CountPolicy.center(2340,3f,90,1760)!!,.1f)
        assertNull(CountPolicy.center(0,3f,0,null))
        assertNull(CountPolicy.center(2340,3f,2210,null))
        assertNull(CountPolicy.center(2340,Float.NaN,0,null))
    }
    @Test fun animationCrossfadesWithoutBlankFrames() {
        assertEquals(0f,CountPolicy.labelAlpha(0f),0f)
        assertEquals(0f,CountPolicy.cardAlpha(1f),0f)
        for(i in 0..100) {
            val x=i/100f
            assertTrue(CountPolicy.cardAlpha(x)+CountPolicy.labelAlpha(x)>.25f)
            assertTrue(CountPolicy.cardScale(x) in .36f..1f)
        }
    }
}
