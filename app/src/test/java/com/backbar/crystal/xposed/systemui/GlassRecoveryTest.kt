package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.glass.GlassFallback
import com.backbar.crystal.xposed.navbar.SwipeVisualPolicy
import org.junit.Assert.*
import org.junit.Test

class GlassRecoveryTest {
    @Test fun idleGlassSurvivesRedrawUntilSourceChanges() {
        for (age in listOf(0L, 999L, 1000L, 1001L, 8500L, 30_000L)) {
            assertTrue(WallpaperPolicy.usableFrame(age,true,true))
            assertEquals(age <= 1000L,WallpaperPolicy.usableFrame(age,true,false))
            assertFalse(WallpaperPolicy.usableFrame(age,false,true))
            assertFalse(WallpaperPolicy.usableFrame(age,false,false))
        }
        assertFalse(WallpaperPolicy.usableFrame(-1L,true,true))
    }

    @Test fun wallpaperSwapDropsStaleImagesButKeepsNewEngineFrame() {
        assertFalse(WallpaperPolicy.keepTracker(23,24,true))
        assertFalse(WallpaperPolicy.keepTracker(-1,-1,true))
        assertFalse(WallpaperPolicy.keepTracker(24,24,false))
        assertTrue(WallpaperPolicy.keepTracker(24,24,true))
    }
    @Test fun wallpaperRetriesCoverSlowSwitchAndStop() {
        val delays = (0..20).mapNotNull(WallpaperPolicy::retryDelay)
        assertEquals(4,delays.size)
        assertTrue(delays.first() < 500L)
        assertTrue(delays.sum() in 5000L..6000L)
        assertNull(WallpaperPolicy.retryDelay(4))
    }
    @Test fun neverPreferAnExpiredFrameToAvailableWallpaper() {
        for (age in 0L..1000L) {
            assertEquals(age<=240,GlassFallback.useLive(age,true))
            assertEquals(age<500,GlassFallback.useLive(age,false))
        }
        assertFalse(GlassFallback.useLive(-1,true))
        assertTrue(GlassFallback.useLive(0,true))
    }
    @Test fun wallpaperAlwaysCoversWindowWithoutAnAspectRatioGate() {
        for (screen in listOf(1080 to 2340,1440 to 3120,720 to 1600,1080 to 2400)) {
            for ((width,height) in listOf(720 to 1554,1340 to 1400,2160 to 2340,500 to 1200)) {
                val k = GlassFallback.cover(screen.first,screen.second,width,height)
                assertTrue(width*k+.01 >= screen.first && height*k+.01 >= screen.second)
                assertTrue(k.isFinite())
            }
        }
        assertEquals(0f,GlassFallback.cover(1080,2340,0,100),0f)
    }
    @Test fun compatibilityLensRefractsMoreAtTheRim() {
        for (light in listOf(0f,.5f,1f)) {
            val scales = (0..9).map { GlassFallback.circleScale(it/9f,light) }
            assertTrue(scales.first()-scales.last()>.3f)
            assertTrue(scales.zipWithNext().all { it.first>it.second })
            assertTrue(scales.all { it in 1f..1.5f })
        }
        assertTrue(GlassFallback.circleScale(.5f,1f)>GlassFallback.circleScale(.5f,0f))
    }
    @Test fun keepHandleOutOfMiddleDuringPartialLayout() {
        assertFalse(SwipeVisualPolicy.reachesBottom(1240,0,2560,3f))
        assertFalse(SwipeVisualPolicy.reachesBottom(620,0,1280,2f))
        assertTrue(SwipeVisualPolicy.reachesBottom(2340,0,2340,3f))
        assertTrue(SwipeVisualPolicy.reachesBottom(2200,40,2340,3f))
        assertFalse(SwipeVisualPolicy.reachesBottom(0,0,0,1f))
    }
}
