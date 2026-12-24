package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import org.junit.Assert.*
import org.junit.Test

class IosNotificationGeometryTest {
    @Test fun explicitShadeStateWinsDuringUnlock() {
        assertTrue(IosNotificationGeometry.locked(1,false))
        assertTrue(IosNotificationGeometry.locked(null,true))
        assertFalse(IosNotificationGeometry.locked(null,false))
        assertFalse(IosNotificationGeometry.locked(0,true))
        assertFalse(IosNotificationGeometry.locked(2,true))
    }
    @Test fun nativeCardsAreIndependentFromRetiredStack() {
        val key = GlassPrefMapper.key(GlassToggle.CRYSTAL_LOCKSCREEN_CARDS)
        assertTrue(key in SyncedPrefKeys.all)
        assertFalse(GlassPrefMapper.default(GlassToggle.CRYSTAL_LOCKSCREEN_CARDS))
        assertNotEquals(key,GlassPrefMapper.key(GlassToggle.STACK_NOTIFICATIONS))
    }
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
    @Test fun onlyDecorateVisibleNativeDrawableBounds() {
        fun visible(l: Int, t: Int, r: Int, b: Int, topClip: Int = 0, bottomClip: Int = 0) =
            IosNotificationGeometry.visibleBounds(l, t, r, b, 1080, 320, topClip, bottomClip)
        assertTrue(visible(0, 0, 1080, 320))
        assertTrue(visible(96, 12, 1080, 280))
        assertFalse(visible(0, 0, 0, 0))
        assertFalse(visible(-1, 0, 1080, 320))
        assertFalse(visible(0, 0, 1080, 321))
        assertFalse(visible(0, 0, 1080, 320, topClip = 1))
        assertFalse(visible(0, 0, 1080, 320, bottomClip = 1))
    }

    @Test fun newToggleIsIndependentAndOffByDefault() {
        val key=GlassPrefMapper.key(GlassToggle.IOS_NOTIFICATION_CENTER)
        assertNotEquals(GlassPrefMapper.key(GlassToggle.NOTIFICATIONS),key)
        assertFalse(GlassPrefMapper.default(GlassToggle.IOS_NOTIFICATION_CENTER))
        assertTrue(key in SyncedPrefKeys.all)
    }
}
