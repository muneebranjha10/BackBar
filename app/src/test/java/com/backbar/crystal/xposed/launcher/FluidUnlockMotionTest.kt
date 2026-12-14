package com.backbar.crystal.xposed.launcher

import org.junit.Assert.*
import org.junit.Test

class FluidUnlockMotionTest {
    @Test fun startAndEndMatchReferenceProportions() {
        assertEquals(3f, FluidUnlockMotion.scale(FluidUnlockMotion.progress(0)), .001f)
        assertEquals(0f, FluidUnlockMotion.alpha(FluidUnlockMotion.progress(0)), .001f)
        assertEquals(1f, FluidUnlockMotion.scale(FluidUnlockMotion.progress(1180)), .001f)
        assertEquals(1f, FluidUnlockMotion.alpha(FluidUnlockMotion.progress(1180)), .001f)
    }
    @Test fun staggerAndBoundedFrames() {
        assertTrue(FluidUnlockMotion.delay(2, .5f) > FluidUnlockMotion.delay(1, .5f))
        assertEquals(380L, FluidUnlockMotion.delay(100, 1f))
        for (t in 0L..1600L step 8) {
            val p = FluidUnlockMotion.progress(t)
            assertTrue(FluidUnlockMotion.scale(p) in .85f..3f)
            assertTrue(FluidUnlockMotion.alpha(p) in 0f..1f)
        }
    }
}
