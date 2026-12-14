package com.backbar.crystal.ui.components.liquid

import org.junit.Assert.assertEquals
import org.junit.Test

class SliderPositionTest {
    @Test fun fingerAndThumbUseSameCoordinates() {
        for (ltr in listOf(true, false)) {
            for (value in listOf(0f, 25f, 50f, 75f, 100f)) {
                val x = sliderCenter(sliderFraction(value, 0f..100f), 320f, 10f, ltr)
                assertEquals(value, sliderValueAt(x, 320f, 10f, ltr, 0f..100f), .001f)
            }
        }
    }

    @Test fun clampsAndSupportsNonZeroRanges() {
        assertEquals(20f, sliderValueAt(-20f, 320f, 10f, true, 20f..80f), .001f)
        assertEquals(80f, sliderValueAt(400f, 320f, 10f, true, 20f..80f), .001f)
        assertEquals(50f, sliderValueAt(160f, 320f, 10f, false, 20f..80f), .001f)
        assertEquals(20f, sliderValueAt(5f, 20f, 10f, true, 20f..80f), .001f)
    }
}
