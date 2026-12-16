package com.backbar.crystal.xposed.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSheetMotionTest {
    @Test fun openingAndClosingTrackFinger() {
        assertEquals(.5f,CoverSheetMotion.progress(0f,500f,1000f),0f)
        assertEquals(.5f,CoverSheetMotion.progress(1f,-500f,1000f),0f)
        assertEquals(0f,CoverSheetMotion.progress(0f,-500f,1000f),0f)
        assertEquals(1f,CoverSheetMotion.progress(1f,500f,1000f),0f)
    }
    @Test fun releaseUsesDirectionAndThreshold() {
        assertEquals(1f,CoverSheetMotion.target(.2f,3000f,3f),0f)
        assertEquals(0f,CoverSheetMotion.target(.8f,-3000f,3f),0f)
        assertEquals(1f,CoverSheetMotion.target(.5f,0f,3f),0f)
        assertEquals(0f,CoverSheetMotion.target(.2f,0f,3f),0f)
    }
    @org.junit.Test fun coverRevealTracksFingerAndReverses() {
        org.junit.Assert.assertEquals(0L,CoverSheetMotion.revealTime(1f))
        org.junit.Assert.assertTrue(CoverSheetMotion.revealTime(.5f) in 180L..200L)
        org.junit.Assert.assertTrue(CoverSheetMotion.revealTime(.19f) in 480L..490L)
        org.junit.Assert.assertEquals(560L,CoverSheetMotion.revealTime(0f))
        org.junit.Assert.assertEquals(0L,CoverSheetMotion.revealTime(Float.NaN))
    }
    @Test fun wallpaperPhaseIsReversibleAndContinuous() {
        var last=0f
        for(i in 0..100) {
            val f=i/100f
            val open=CoverSheetMotion.dragWallpaperAlpha(0f,0f,f)
            val close=CoverSheetMotion.dragWallpaperAlpha(1f,1f,f)
            assertEquals(open,close,0f)
            org.junit.Assert.assertTrue(open>=last)
            last=open
        }
        assertEquals(1f,last,0f)
        assertEquals(0f,CoverSheetMotion.wallpaperAt(.25f),0f)
    }
    @Test fun committedReleaseRevealsWallpaperEvenIfFullyDragged() {
        assertEquals(0f,CoverSheetMotion.settleWallpaperAlpha(0f,1f,0f),0f)
        assertEquals(.5f,CoverSheetMotion.settleWallpaperAlpha(0f,1f,.5f),.0001f)
        assertEquals(1f,CoverSheetMotion.settleWallpaperAlpha(0f,1f,1f),0f)
        assertEquals(0f,CoverSheetMotion.edgeOpacity(1f,1f),0f)
    }
    @Test fun canceledOpeningAndClosingRemainClear() {
        assertEquals(0f,CoverSheetMotion.settleWallpaperAlpha(0f,0f,.5f),0f)
        assertEquals(1f,CoverSheetMotion.dragWallpaperAlpha(1f,1f,1f),0f)
        org.junit.Assert.assertTrue(CoverSheetMotion.dragWallpaperAlpha(1f,1f,.5f)<.2f)
        assertEquals(0f,CoverSheetMotion.settleWallpaperAlpha(1f,0f,1f),0f)
    }
    @Test fun clockVisibleOnClearMovingSheet() {
        assertEquals(0f,CoverSheetMotion.clockOpacity(0f),0f)
        assertEquals(1f,CoverSheetMotion.clockOpacity(.25f),0f)
        assertEquals(0f,CoverSheetMotion.dragWallpaperAlpha(0f,0f,.25f),0f)
    }
    @Test fun openingReversesIconTimelineOnlyAsWallpaperReveals() {
        assertEquals(1200L,CoverSheetMotion.hideTime(0f,1200L))
        assertEquals(560L,CoverSheetMotion.hideTime(.25f,1200L))
        org.junit.Assert.assertTrue(CoverSheetMotion.hideTime(.5f,1200L) in 410L..420L)
        assertEquals(0L,CoverSheetMotion.hideTime(1f,1200L))
    }
    @Test fun outsideShadowOnlyDuringGlassTransition() {
        assertEquals(0f,CoverSheetMotion.outsideDim(0f,0f),0f)
        assertEquals(.08f,CoverSheetMotion.outsideDim(.5f,0f),.0001f)
        assertEquals(.04f,CoverSheetMotion.outsideDim(.5f,.5f),.0001f)
        assertEquals(0f,CoverSheetMotion.outsideDim(1f,1f),0f)
        assertEquals(0f,CoverSheetMotion.outsideDim(Float.NaN,0f),0f)
    }
    @Test fun closingExposesClearGlassBeforeSheetLeaves() {
        org.junit.Assert.assertTrue(CoverSheetMotion.dragWallpaperAlpha(1f,1f,.64f)<.5f)
        assertEquals(0f,CoverSheetMotion.settleWallpaperAlpha(1f,0f,.82f),.0001f)
        assertEquals(1f,CoverSheetMotion.edgeOpacity(.5f,0f),.0001f)
    }
    @Test fun coverHandleAvoidsReservedNavigationRegion() {
        val p=com.backbar.crystal.xposed.navbar.PillGeometry.calculateCoverHandle(1080,1080,2400,96,3f)!!
        assertEquals(2280f,p.bottom,.001f)
        val original=com.backbar.crystal.xposed.navbar.PillGeometry.calculateKeyguard(1080,1080,2400)!!
        assertEquals(original.right-original.left,p.right-p.left,0f)
        assertEquals(original.bottom-original.top,p.bottom-p.top,0f)
    }
    @Test fun interruptedSwipeReturnsToStartingEndpoint() {
        assertEquals(1f,CoverSheetMotion.cancelTarget(1f),0f)
        assertEquals(0f,CoverSheetMotion.cancelTarget(0f),0f)
    }
    @Test fun releaseIsSlowContinuousAndMonotone() {
        org.junit.Assert.assertEquals(820L,CoverSheetMotion.releaseDuration(1f))
        for(velocity in listOf(-5000f,0f,5000f)) {
            var previous=0f
            for(i in 0..100) {
                val p=CoverSheetMotion.releaseProgress(i/100f,-1f,velocity,2400f,820L)
                org.junit.Assert.assertTrue(p>=previous-.00001f)
                previous=p
            }
            assertEquals(1f,previous,0f)
        }
        assertEquals(1f,CoverSheetMotion.iconScale(0f),0f)
        assertEquals(1.015f,CoverSheetMotion.iconScale(1f),.00001f)
    }

    @Test fun ordinaryPhonePullCanOpenAndCloseFromEitherEnd() {
        for (density in listOf(1f, 2.75f, 3f, 4f)) {
            val height = 800f * density
            assertEquals(1f, CoverSheetMotion.releaseTarget(0f, .12f, 0f, height, density), 0f)
            assertEquals(0f, CoverSheetMotion.releaseTarget(1f, .88f, 0f, height, density), 0f)
            assertEquals(0f, CoverSheetMotion.releaseTarget(0f, .02f, 0f, height, density), 0f)
            assertEquals(1f, CoverSheetMotion.releaseTarget(1f, .98f, 0f, height, density), 0f)
        }
    }

    @Test fun badReleaseReturnsToStartAndReversedFlingWins() {
        assertEquals(0f, CoverSheetMotion.releaseTarget(0f, .3f, -3000f, 2400f, 3f), 0f)
        assertEquals(1f, CoverSheetMotion.releaseTarget(1f, .7f, 3000f, 2400f, 3f), 0f)
        assertEquals(1f, CoverSheetMotion.releaseTarget(1f, .2f, Float.NaN, 2400f, 3f), 0f)
        assertEquals(0f, CoverSheetMotion.releaseTarget(0f, .9f, 1200f, 0f, 3f), 0f)
    }
}
