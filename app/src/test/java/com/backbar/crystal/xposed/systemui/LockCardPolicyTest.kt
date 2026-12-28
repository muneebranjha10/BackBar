package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import org.junit.Assert.*
import org.junit.Test

class LockCardPolicyTest {
    @Test fun singleStopsAtTheSensorOrShelfAndNeverMovesUp() {
        assertEquals(1193f,StackPlacement.single(2340,320,1800,1713,180f,200)!!,0f)
        assertEquals(1000f,StackPlacement.single(2340,320,1200,1713,180f,200)!!,0f)
        assertNull(StackPlacement.single(2340,320,1200,1713,1010f,200))
    }

    @Test fun displayBoundsCanBeOffCenter() {
        val sensor = SensorZone.measured(1080, 2400, 340, 1640, 502, 1802)!!
        assertTrue(sensor.covers(330f, 1632f, 12f))
        assertFalse(sensor.covers(540f, 1700f, 12f))
        assertFalse(sensor.covers(Float.NaN, 1720f, 12f))
        assertEquals(1622, StackPlacement.clearance(2400, 3f, sensor.top, false))
        val layout = PinLayoutSpec.create(1080,2400,3f,sensor.top,true)!!
        assertTrue(layout.bottom < sensor.top)
    }

    @Test fun samsungReportsDistanceToTopFromBottom() {
        val zone = SensorZone.samsung(1080,2340,575,175)!!
        assertEquals(1765,zone.top)
        assertEquals(175,zone.right - zone.left)
        assertEquals(1940,zone.bottom)
        assertNull(SensorZone.samsung(1080,2340,0,152))
        assertNull(SensorZone.samsung(1080,2340,110,152))
        assertNull(SensorZone.samsung(2340,1080,350,152))
        assertNull(SensorZone.measured(1080,2340,0,0,1080,2340))
        assertNull(SensorZone.measured(1080,2340,460,1900,460,2030))
    }

    @Test fun pausedReaderDoesNotMoveTheKeys() {
        assertTrue(SensorZone.reserve(true,false))
        assertTrue(SensorZone.reserve(null,null))
        assertTrue(SensorZone.reserve(false,true))
        assertFalse(SensorZone.reserve(false,false))
        assertFalse(SensorZone.reserve(false,null))
    }

    @Test fun englishLegendsFollowTheStaticLabel() {
        for (label in listOf("٢","۲","२","2")) {
            assertEquals("2",IosPin.englishLabel(label))
            assertEquals("ABC",IosPin.legend(label))
        }
        assertEquals("WXYZ",IosPin.legend("۹"))
        assertEquals("",IosPin.legend("0"))
        assertEquals("12",IosPin.englishLabel("12"))
    }

    @Test fun samsungInsetDoesNotExtendPastTheHost() {
        assertEquals(850,IosNotificationGeometry.width(900,850,870))
        assertEquals(870,IosNotificationGeometry.width(900,-1,870))
        assertEquals(900,IosNotificationGeometry.width(900,1000,0))
    }

    @Test fun explicitFadeWinsOverSamsungBlurFallback() {
        assertEquals(0,IosNotificationGeometry.ink(0,255,true))
        assertEquals(88,IosNotificationGeometry.ink(-1,88,true))
        assertEquals(255,IosNotificationGeometry.ink(null,null,true))
        assertEquals(0,IosNotificationGeometry.ink(null,null,false))
    }

    @Test fun retiredHomeStackCannotActivateTheLockDeck() {
        val key = GlassPrefMapper.key(GlassToggle.STACK_NOTIFICATIONS)
        assertTrue(key in SyncedPrefKeys.all)
        assertNotEquals(PrefKeys.STACK_NOTIFICATIONS,key)
        assertFalse(GlassPrefMapper.default(GlassToggle.STACK_NOTIFICATIONS))
    }
}
