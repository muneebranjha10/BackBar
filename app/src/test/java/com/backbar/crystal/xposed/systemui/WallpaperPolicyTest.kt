package com.backbar.crystal.xposed.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPolicyTest {
    @Test fun staticCopiesRestUntilRefreshOrRelock() {
        assertFalse(WallpaperPolicy.refreshDue(false, 59_999, true, false, true))
        assertTrue(WallpaperPolicy.refreshDue(false, 60_000, true, false, true))
        assertTrue(WallpaperPolicy.refreshDue(true, 20, true, false, true))
        assertTrue(WallpaperPolicy.refreshDue(false, 1_000, false, false, true))
    }

    @Test fun gestureSamplesStaySmallOnLargeDisplays() {
        assertEquals(640f, WallpaperPolicy.scale(1440, 3200) * 3200f, .01f)
        assertEquals(640f, WallpaperPolicy.scale(3200, 1440) * 3200f, .01f)
        assertEquals(2160f, WallpaperPolicy.scale(1440, 3200, cover = true) * 3200f, .01f)
        assertEquals(1f, WallpaperPolicy.scale(320, 540), 0f)
        assertEquals(0f, WallpaperPolicy.scale(0, 540), 0f)
    }

    @Test fun localPreviewThrottlesRetriesEvenIfTheBridgeRejectedIt() {
        for (tick in 1..6) {
            assertFalse(WallpaperPolicy.refreshDue(false, tick * 1500L, true, false))
        }
        assertTrue(WallpaperPolicy.refreshDue(false, 10_000, true, false))
        assertTrue(WallpaperPolicy.refreshDue(false, 1500, false, false))
        assertFalse(WallpaperPolicy.refreshDue(false, 250, false, false))
    }

    @Test fun frozenSurfaceStaysAfterUnlockAndNextLockCanRefreshImmediately() {
        assertFalse(WallpaperPolicy.refreshDue(false, 60_000, true, true))
        assertTrue(WallpaperPolicy.refreshDue(true, 50, true, false))
    }

    @Test fun sharedWallpaperRequiresKnownHomeAndNoSeparateLock() {
        assertTrue(WallpaperPolicy.sharedLock(-1,37,false))
        assertFalse(WallpaperPolicy.sharedLock(39,37,false))
        assertFalse(WallpaperPolicy.sharedLock(-1,37,true))
        assertFalse(WallpaperPolicy.sharedLock(-1,-1,false))
        assertFalse(WallpaperPolicy.sharedLock(0,37,false))
    }

    @Test fun eachSurfaceCanLoadWithoutEnablingTheOtherTwo() {
        assertTrue(WallpaperPolicy.allowGlass(true,false,true,false,false))
        assertTrue(WallpaperPolicy.allowGlass(true,false,false,true,false))
        assertTrue(WallpaperPolicy.allowGlass(true,false,false,false,true))
        assertFalse(WallpaperPolicy.allowGlass(true,true,true,true,true))
        assertFalse(WallpaperPolicy.allowGlass(false,false,true,true,true))
        assertFalse(WallpaperPolicy.allowGlass(true,false,false,false,false))
    }

    @Test fun rejectLatePhotoAfterChangeSwitchOrSleep() {
        assertTrue(WallpaperPolicy.sameRequest(4,4,0,0,true))
        assertFalse(WallpaperPolicy.sameRequest(5,4,0,0,true))
        assertFalse(WallpaperPolicy.sameRequest(4,4,10,0,true))
        assertFalse(WallpaperPolicy.sameRequest(4,4,0,0,false))
        assertFalse(WallpaperPolicy.sameRequest(4,4,-1,-1,true))
        assertEquals(listOf(250L,650L,1500L,3000L,null),(0..4).map { WallpaperPolicy.retryDelay(it) })
    }
}
