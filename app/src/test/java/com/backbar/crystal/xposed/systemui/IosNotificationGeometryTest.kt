package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import org.junit.Assert.*
import org.junit.Test

class IosNotificationGeometryTest {
    @Test fun contourFitsNativeCard() {
        assertEquals(69f,IosNotificationGeometry.radius(1080f,300f,3f),0f)
        assertEquals(20f,IosNotificationGeometry.radius(1080f,40f,3f),0f)
        assertEquals(0f,IosNotificationGeometry.radius(Float.NaN,40f,3f),0f)
    }
    @Test fun lockScreenBackgroundIsSupportedAndTransientRowsStayNative() {
        assertTrue(IosNotificationGeometry.eligible(255,false,false,false,false))
        assertFalse(IosNotificationGeometry.eligible(0,false,false,false,false))
        assertTrue(IosNotificationGeometry.eligible(255,true,false,false,false))
        assertFalse(IosNotificationGeometry.eligible(255,false,true,false,false))
        assertFalse(IosNotificationGeometry.eligible(255,false,false,true,false))
        assertFalse(IosNotificationGeometry.eligible(255,false,false,false,true))
    }
    @Test fun newToggleIsIndependentAndOffByDefault() {
        val key=GlassPrefMapper.key(GlassToggle.IOS_NOTIFICATION_CENTER)
        assertNotEquals(GlassPrefMapper.key(GlassToggle.NOTIFICATIONS),key)
        assertFalse(GlassPrefMapper.default(GlassToggle.IOS_NOTIFICATION_CENTER))
        assertTrue(key in SyncedPrefKeys.all)
    }
}
