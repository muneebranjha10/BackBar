package com.backbar.crystal.xposed.glass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderGeometryTest {
    private val radii = floatArrayOf(10f, 10f, 10f, 10f)

    @Test fun rejectsInvalidGeometry() {
        assertTrue(RenderGeometry.valid(100f, 50f, 1f, radii))
        assertFalse(RenderGeometry.valid(Float.NaN, 50f, 1f, radii))
        assertFalse(RenderGeometry.valid(100f, 0f, 1f, radii))
        assertFalse(RenderGeometry.valid(100f, 50f, Float.POSITIVE_INFINITY, radii))
        assertFalse(RenderGeometry.valid(100f, 50f, 0f, radii))
        assertFalse(RenderGeometry.valid(100f, 50f, 1f, FloatArray(3)))
        assertFalse(RenderGeometry.valid(100f, 50f, 1f, floatArrayOf(0f, 0f, Float.NaN, 0f)))
    }

    @Test fun boundsGpuRecordings() {
        assertTrue(RenderGeometry.validNode(1440, 3200))
        assertFalse(RenderGeometry.validNode(0, 100))
        assertFalse(RenderGeometry.validNode(8192, 8192))
        assertFalse(RenderGeometry.validNode(Int.MAX_VALUE, Int.MAX_VALUE))
    }
}
