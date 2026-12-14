package com.backbar.crystal.xposed.systemui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCoverTransitionTest {
    @Test fun movesBothDirectionsWithNativeFraction() {
        assertEquals(-2400f,HomeCoverTransition.shift(0f,2400f),0f)
        assertEquals(-1200f,HomeCoverTransition.shift(.5f,2400f),0f)
        assertEquals(0f,HomeCoverTransition.shift(1f,2400f),0f)
    }
    @Test fun glassFadesAtBothEnds() {
        assertEquals(0f,HomeCoverTransition.opacity(0f),0f)
        assertEquals(1f,HomeCoverTransition.opacity(.5f),0f)
        assertEquals(0f,HomeCoverTransition.opacity(1f),0f)
        assertEquals(0f,HomeCoverTransition.opacity(Float.NaN),0f)
    }
}
