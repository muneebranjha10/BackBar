package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class PinMeasureRetryTest {
    @Test fun waitForTheNextNativeLayoutAfterACollapsedFirstMeasure() {
        val retry = PinMeasureRetry()
        repeat(6) { assertTrue(retry.afterIncompleteMeasure()) }
        assertFalse(retry.afterIncompleteMeasure())
        assertFalse(retry.afterLayout(waiting = true, layoutChanged = false))
        assertFalse(retry.afterLayout(waiting = false, layoutChanged = true))
        // Ten recognisable views now exist, even when individual keys
        // inherited onLayout and supplied no hook callback.
        assertTrue(retry.afterLayout(waiting = true, layoutChanged = true))
        retry.reset() // successful fit/new entrance
        assertTrue(retry.afterIncompleteMeasure())
    }

    @Test fun incompatibleHierarchyDoesNotPollOrRelayoutForever() {
        val retry = PinMeasureRetry()
        repeat(3) { assertTrue(retry.afterLayout(waiting = true, layoutChanged = true)) }
        repeat(120) { assertFalse(retry.afterLayout(waiting = true, layoutChanged = true)) }
        retry.reset() // another viewport/configuration
        assertTrue(retry.afterLayout(waiting = true, layoutChanged = true))
    }
}
