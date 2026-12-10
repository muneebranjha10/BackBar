package com.backbar.crystal.xposed.glass

import org.junit.Assert.*
import org.junit.Test

class CaptureBudgetTest {
    @Test fun largeCropsReduceScale() {
        assertEquals(.75f,CaptureBudget.scale(.75f,100_000L,60),.001f)
        assertTrue(CaptureBudget.scale(.75f,5_000_000L,30)<.5f)
        assertTrue(CaptureBudget.scale(.75f,5_000_000L,60)>CaptureBudget.scale(.75f,5_000_000L,30))
        assertEquals(.25f,CaptureBudget.scale(Float.NaN,0L,0),0f)
    }
}
