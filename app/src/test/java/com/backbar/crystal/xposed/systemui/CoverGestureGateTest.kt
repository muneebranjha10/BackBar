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

    @Test fun leftAndCentreKeepRightQuickSettingsNative() {
        assertTrue(CoverGestureGate.inCoverRegion(0f, 1080))
        assertTrue(CoverGestureGate.inCoverRegion(540f, 1080))
        assertFalse(CoverGestureGate.inCoverRegion(800f, 1080))
        assertFalse(CoverGestureGate.inCoverRegion(-1f, 1080))
        assertFalse(CoverGestureGate.inCoverRegion(0f, 0))
        assertFalse(CoverGestureGate.inCoverRegion(Float.NaN, 1080))
    }

    @Test fun earlyMoveCanWaitForTheSameLauncherWithinNativeSlop() {
        gate.begin(target, 100)
        assertTrue(gate.pending(target, 100, 106, 7f, 20))
        gate.acknowledge(target, 100)
        assertFalse(gate.pending(target, 100, 110, 12f, 20))
        assertTrue(gate.take(target, 100, 111))
    }

    @Test fun neverStealALateOrAlreadyCommittedSwipe() {
        gate.begin(target, 100)
        assertFalse(gate.pending(target, 100, 115, 20f, 20))
        assertFalse(gate.pending(target, 100, 601, 2f, 20))
        assertFalse(gate.pending(Any(), 100, 108, 2f, 20))
        assertFalse(gate.pending(target, 111, 117, 6f, 20))
        gate.clear()
        assertFalse(gate.pending(target, 100, 118, 9f, 20))
    }
}
