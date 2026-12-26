package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class StackPullTest {
    @Test fun oneCoalescedMoveAndReleaseStillRecognizeShortFlick() {
        for (start in listOf(0f, 1f)) {
            val deck = StackPull(start, 3f, 24f, 450f, downTime = 50L)
            val dy = if (start == 0f) -112f else 112f
            deck.move(0f, dy, 81L)
            deck.move(0f, dy, 91L)
            assertEquals(start == 0f, deck.finish(false, false))
        }
    }

    @Test fun badMetricsLeaveNativePositionIntact() {
        for (density in listOf(-1f, 0f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val deck = StackPull(0f, density, 24f, 450f)
            assertEquals(0f, deck.move(0f, -390f, 100L), 0f)
            assertFalse(deck.finish(false, true))
        }
    }

    private fun drag() = StackPull(0f, 3f, 24f, 450f)

    @Test fun middlePullCanBeReversedBeforeRelease() {
        val deck = drag()
        assertEquals(0f, deck.move(0f, -12f, 0L), 0f)
        assertEquals(.5f, deck.move(2f, -249f, 100L), .001f)
        assertEquals(1f, deck.move(4f, -600f, 220L), 0f)
        assertEquals(0f, deck.move(1f, -17f, 300L), 0f)
        assertFalse(deck.finish(false, false))
    }

    @Test fun tapExpandsFrontButDoesNotActivateAHiddenCard() {
        val deck = drag()
        deck.move(3f, 4f, 12L)
        assertTrue(deck.finish(false, true))
        assertFalse(deck.finish(false, false))
        assertFalse(deck.finish(true, true))
    }

    @Test fun sidewaysAndDownwardGesturesCannotOpenTheStack() {
        for ((x, y) in listOf(321f to -102f, 6f to 230f)) {
            val deck = drag()
            assertEquals(0f, deck.move(x, y, 16L), 0f)
            assertFalse(deck.finish(false, true))
        }
    }

    @Test fun cancelledTouchesAndInvalidPointsCannotCommit() {
        val deck = drag()
        deck.move(0f, -322f, 12L)
        assertFalse(deck.finish(true, true))
        deck.move(Float.NaN, -240f, 80L)
        assertFalse(deck.finish(false, true))
    }

    @Test fun shortFlickOpensButASlowShortPullCloses() {
        val deck = drag()
        deck.move(0f, -30f, 100L)
        deck.move(0f, -108f, 117L)
        assertTrue(deck.finish(false, false))
        deck.move(0f, -108f, 300L)
        assertFalse(deck.finish(false, false))
    }

    @Test fun pullResistanceIsConsistentAcrossDensitiesAndFrameRates() {
        for (d in listOf(1f, 2.75f, 3f, 4f)) for (hz in listOf(60, 90, 120)) {
            val deck = StackPull(0f, d, 8f * d, 800f * d)
            var old = 0f
            for (frame in 0..hz) {
                val progress = deck.move(0f, -d * 200f * frame / hz, frame * 1000L / hz)
                assertTrue(progress in old..1f)
                old = progress
            }
            assertEquals(1f, old, 0f)
            assertTrue(deck.finish(false, false))
        }
    }

    @Test fun repeatedReleaseSamplePreservesFlickButNotAfterAHold() {
        val deck = drag()
        deck.move(0f, -30f, 100L)
        deck.move(0f, -93f, 119L)
        for (t in listOf(126L, 135L, 144L)) deck.move(0f, -93f, t)
        assertTrue(deck.finish(false, false))
        deck.move(0f, -93f, 224L)
        assertFalse(deck.finish(false, false))
    }

    @Test fun openDeckTracksDownwardDragAndCancellation() {
        val deck = StackPull(1f, 3f, 24f, 450f)
        assertEquals(1f, deck.move(0f, 13f, 0L), 0f)
        assertEquals(.5f, deck.move(0f, 249f, 150L), .001f)
        assertFalse(deck.finish(false, false))
        assertTrue(deck.finish(true, false))
        assertEquals(1f, deck.move(0f, 15f, 260L), 0f)
        assertTrue(deck.finish(false, false))
    }

    @Test fun shortDownwardFlickAndSlowPullSettleDifferently() {
        for (flick in listOf(true, false)) {
            val deck = StackPull(1f, 3f, 24f, 450f)
            deck.move(0f, 33f, 100L)
            deck.move(0f, 102f, if (flick) 120L else 320L)
            assertEquals(!flick, deck.finish(false, false))
        }
    }
}
