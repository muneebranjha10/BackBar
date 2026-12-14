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
}
