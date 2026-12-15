package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class CoverGestureGateTest {
    private val target = Any()
    private val gate = CoverGestureGate<Any>()

    @Test fun noReplyLeavesSwipeWithSamsung() {
        gate.begin(target, 100)
        assertFalse(gate.take(target, 100, 112))
        gate.acknowledge(target, 100)
        assertFalse(gate.take(target, 100, 113))
    }

    @Test fun freshApprovalWorksOnce() {
        gate.begin(target, 100)
        gate.acknowledge(target, 100)
        assertTrue(gate.take(target, 100, 118))
        assertFalse(gate.take(target, 100, 119))
    }

    @Test fun oldGestureAndLauncherRepliesAreIgnored() {
        gate.begin(target, 101)
        gate.acknowledge(target, 100)
        gate.acknowledge(Any(), 101)
        assertFalse(gate.take(target, 101, 120))
        gate.begin(target, 102)
        gate.acknowledge(target, 102)
        assertFalse(gate.take(Any(), 102, 122))
    }

    @Test fun cancelledAndDelayedSwipesDoNotOpenLater() {
        gate.begin(target, 22)
        gate.acknowledge(target, 22)
        gate.clear()
        assertFalse(gate.take(target, 22, 80))
        assertFalse(CoverGestureGate.fresh(22, 523))
        assertFalse(CoverGestureGate.fresh(22, 21))
        assertFalse(CoverGestureGate.fresh(-1, 21))
    }
}
