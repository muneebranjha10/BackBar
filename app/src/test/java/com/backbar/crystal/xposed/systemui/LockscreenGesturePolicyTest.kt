package com.backbar.crystal.xposed.systemui

import org.junit.Assert.assertEquals
import org.junit.Test
import com.backbar.crystal.xposed.systemui.LockscreenGesturePolicy.Route

class LockscreenGesturePolicyTest {
    @Test fun lowerQuarterCannotBeConsumedByTheMiddleNotificationSwipe() {
        for (height in listOf(1600f,2340f,3200f)) for (i in 76..100) {
            assertEquals(Route.STOCK, LockscreenGesturePolicy.route(height*(i/100f),
                height,0f,-500f,2.8125f,18f))
        }
    }

    @Test fun bottomUpKeepsNativeUnlock() {
        assertEquals(Route.STOCK, LockscreenGesturePolicy.route(2350f,2400f,10f,-400f,3f,24f))
    }
    @Test fun middleUpRoutesToNotifications() {
        assertEquals(Route.NOTIFICATIONS, LockscreenGesturePolicy.route(1200f,2400f,10f,-400f,3f,24f))
    }
    @Test fun tapsAndInvalidGeometryKeepStock() {
        assertEquals(Route.STOCK, LockscreenGesturePolicy.route(1200f,2400f,2f,-5f,3f,24f))
        assertEquals(Route.STOCK, LockscreenGesturePolicy.route(Float.NaN,2400f,0f,-400f,3f,24f))
    }
    @Test fun nonUpwardSwipeDoesNotBecomeUnlock() {
        assertEquals(Route.CANCEL, LockscreenGesturePolicy.route(1200f,2400f,300f,5f,3f,24f))
        assertEquals(Route.STOCK, LockscreenGesturePolicy.route(2350f,2400f,0f,150f,3f,24f))
    }
    @Test fun statusAndBottomStripsNeverBecomeStackGestures() {
        for (h in listOf(1920f, 2340f, 2416f)) for (y in listOf(.15f, .86f, .98f)) {
            assertEquals(Route.STOCK, LockscreenGesturePolicy.route(y * h, h, 3f, -520f, 3f, 20f))
        }
    }

    @Test fun downFromEmptyMiddleFoldsAnExpandedDeck() {
        assertEquals(Route.COLLAPSE, LockscreenGesturePolicy.route(1250f, 2340f, 15f, 350f, 3f, 18f))
    }
}
