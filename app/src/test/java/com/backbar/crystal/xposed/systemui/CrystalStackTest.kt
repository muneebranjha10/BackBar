package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.notifications.StackGeometry
import org.junit.Assert.*
import org.junit.Test

class CrystalStackTest {
    @Test fun oneCommitAfterBurstOfArrivalsAtDifferentFrameRates() {
        for (rate in listOf(60, 90, 120)) {
            val state = StackArrival()
            var commits = 0
            repeat(rate) { frame ->
                val now = frame * 1000L / rate
                val result = state.decide(now, changed = now < 220L, moving = now < 325L, safe = true)
                if (now < 325L) assertEquals(StackArrival.Action.HOLD, result)
                if (result == StackArrival.Action.COMMIT) commits++
            }
            assertEquals(1, commits)
            assertFalse(state.pending)
        }
    }

    @Test fun releaseUnsafeRowsWithoutWaitingForAnimations() {
        val state = StackArrival()
        assertEquals(StackArrival.Action.IDLE, state.decide(0, false, false, true))
        assertEquals(StackArrival.Action.HOLD, state.decide(1, true, true, true))
        assertEquals(StackArrival.Action.COMMIT, state.decide(2, false, true, false))
        assertEquals(StackArrival.Action.IDLE, state.decide(3, false, false, true))
    }

    @Test fun shortBurstSettlesOnceEvenWithoutVendorAnimationFlag() {
        val state = StackArrival()
        for (i in 0..10) {
            val now = 15L * i
            assertEquals(StackArrival.Action.HOLD, state.decide(now, true, false, true))
            assertEquals(StackArrival.Action.HOLD, state.decide(now+8, false, false, true))
        }
        assertEquals(StackArrival.Action.COMMIT, state.decide(186L, false, false, true))
        assertEquals(StackArrival.Action.IDLE, state.decide(202L, false, false, true))
    }

    @Test fun nativeTargetsDoNotAccumulateOurTranslations() {
        var native = 525f
        for (frame in 1..90) {
            val target = 525f + frame * 2f
            native = StackArrival.baseline(native, 1490f, target)
            repeat(3) { native = StackArrival.baseline(native, 1490f, 1490f) }
            assertEquals(target, native, 0f)
        }
        assertEquals(native, StackArrival.baseline(native, 1490f, Float.NaN), 0f)
    }

    @Test fun incomingThirdCardKeepsTheOldStackBottomFixed() {
        for (d in listOf(2f, 2.75f, 3f, 4f)) {
            val old = StackPlacement.fit(2340, 0, 2340, 1802, 640f, 200, 1040f, 2, null, d)!!
            val next = StackPlacement.fit(2340, 0, 2340, 1802, 420f, 182, 1040f, 3, null, d)!!
            var last = 420f
            for (frame in 0..60) {
                val p = NotificationSpring.progress(frame / 60f)
                val incoming = StackArrival.mix(420f, next.front, p)
                assertTrue(incoming >= last && incoming <= next.front)
                val prior = StackArrival.mix(old.front,
                    StackGeometry.top(1,182f,200f,next.front,640f,d,0f), p)
                assertEquals(old.front, prior, .001f)
                val rear = StackArrival.mix(old.bottom-200f,
                    StackGeometry.top(2,182f,200f,next.front,840f,d,0f), p)
                assertEquals(old.bottom, rear+200f, .001f)
                assertTrue(StackGeometry.reveal(1, prior, incoming+182f, 200) in 0..200)
                last = incoming
            }
            assertEquals(next.front, last, 0f)
        }
    }

    @Test fun aSecondArrivalStartsAtTheCurrentDisplayedPosition() {
        val current = StackArrival.mix(400f, 1500f, .43f)
        assertEquals(current, StackArrival.mix(current, 1530f, 0f), 0f)
        assertEquals(1530f, StackArrival.mix(current, 1530f, 1f), 0f)
        assertEquals(1530f, StackArrival.mix(current, 1530f, Float.NaN), 0f)
    }

    @Test fun clearBottomWhenFingerprintIsOffEvenOnS23() {
        val limit = PinLegibility.keypadLimit("SM-S911B", true, false, 2340, 2120, null)
        val grid = PinLayoutSpec.create(1080, 2340, 3f, limit)!!
        assertEquals(203, grid.diameter)
        assertEquals(1846, grid.y(3))
        assertEquals(1090, grid.y(0))
        assertEquals(536, grid.promptY)
        assertEquals(2183, grid.emergencyY)
        assertEquals(2120, PinLegibility.keypadLimit("no sensor", false, null, 2340, 2120, null))
    }

    @Test fun centerWithFingerprintAndKeepCloserTargetsClear() {
        val limit = PinLegibility.keypadLimit("SM-S911B", true, true, 2340, 2120, 1820)
        val grid = PinLayoutSpec.create(1080, 2340, 3f, limit)!!
        assertEquals(1778, limit)
        assertEquals(195, grid.diameter)
        assertEquals(1645, grid.y(3))
        assertTrue(grid.bottom < 1778)
        assertEquals(1700, PinLegibility.keypadLimit("SM-S911B", true, true, 2340, 2120, 1700))
        assertEquals(1713, PinLegibility.keypadLimit("SM-S911B", true, null, 2340, 2120, null))
        assertEquals(1700, PinLegibility.keypadLimit("SM-S911B", true, false, 2340, 2120, 1700))
    }

    @Test fun cardUsesMeasuredGapOrLowerFallback() {
        assertEquals(1802, StackPlacement.clearance(2340, 3f, 1820, true))
        assertEquals(1802, StackPlacement.clearance(2340, 3f, null, true))
        assertEquals(2340, StackPlacement.clearance(2340, 3f, null, false))
        assertEquals(1652, StackPlacement.clearance(2340, 3f, 1670, true))
        assertEquals(0, StackPlacement.clearance(2340, Float.NaN, 1700, true))
    }

    @Test fun releaseLightFadesSmoothlyWithinBounds() {
        assertEquals(0f, CrystalLight.intensity(Float.NaN), 0f)
        assertEquals(0f, CrystalLight.intensity(-1f), 0f)
        assertEquals(1f, CrystalLight.intensity(2f), 0f)
        var last = 1f
        for (frame in 0..100) {
            val pose = PinReference.release(PinKeyFrames.held, frame / 100f, false)
            val light = CrystalLight.intensity(pose.light)
            assertTrue(light in 0f..last)
            last = light
        }
        assertEquals(0f, last, 0f)
        assertTrue(CrystalLight.intensity(.1f) > .2f)
        assertTrue(CrystalLight.CARD in .8f..1f)
    }
}
