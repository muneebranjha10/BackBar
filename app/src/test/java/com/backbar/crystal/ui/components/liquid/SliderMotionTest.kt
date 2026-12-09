package com.backbar.crystal.ui.components.liquid

import org.junit.Assert.assertEquals
import org.junit.Test

class SliderMotionTest {
    @Test fun thumbAndTrackShareAbsolutePosition() {
        for (i in 0..100) {
            val x = 20f + 260f * i / 100f
            val value = SliderMotion.valueAt(x, 300f, 20f, 0f..100f, true)
            assertEquals(i.toFloat(), value, .001f)
            assertEquals(i / 100f, SliderMotion.fraction(value, 0f..100f), .001f)
        }
    }
    @Test fun edgesAndRtlAreClamped() {
        assertEquals(0f, SliderMotion.valueAt(-30f,300f,20f,0f..100f,true),0f)
        assertEquals(100f, SliderMotion.valueAt(350f,300f,20f,0f..100f,true),0f)
        assertEquals(100f, SliderMotion.valueAt(20f,300f,20f,0f..100f,false),0f)
        assertEquals(0f, SliderMotion.valueAt(280f,300f,20f,0f..100f,false),0f)
    }
    @Test fun nonZeroMinimumAndRapidReversal() {
        val range = 10f..90f
        assertEquals(50f, SliderMotion.valueAt(150f,300f,20f,range,true),.001f)
        assertEquals(90f, SliderMotion.valueAt(280f,300f,20f,range,true),.001f)
        assertEquals(10f, SliderMotion.valueAt(20f,300f,20f,range,true),.001f)
        assertEquals(0f, SliderMotion.fraction(Float.NaN,range),0f)
    }
}
