package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class StackSwipeTest {
    private fun action(dx: Float, dy: Float, age: Long = 34L, expanded: Boolean = false,
                       pointers: Int = 1) = StackSwipe.decide(dx, dy, 24f, age, 500, expanded, pointers)

    @Test fun foldedStackTakesTheFirstVerticalMotionInEitherDirection() {
        assertEquals(StackSwipe.Result.WAIT, action(1f, -24f))
        assertEquals(StackSwipe.Result.TAKE, action(8f, 25f))
        assertEquals(StackSwipe.Result.TAKE, action(8f, -25f))
        assertEquals(StackSwipe.Result.TAKE, action(8f, 315f))
    }

    @Test fun holdsTapsDismissalAndMultitouchStayWithSamsung() {
        assertEquals(StackSwipe.Result.WAIT, action(1f, 2f, 25L))
        assertEquals(StackSwipe.Result.PASS, action(1f, 91f, 525L))
        assertEquals(StackSwipe.Result.PASS, action(82f, -51f))
        assertEquals(StackSwipe.Result.PASS, action(5f, -151f, pointers = 2))
        assertEquals(StackSwipe.Result.PASS, action(Float.NaN, 50f))
    }

    @Test fun expandedDeckOnlyCapturesCollapse() {
        assertEquals(StackSwipe.Result.PASS, action(0f, -85f, expanded = true))
        assertEquals(StackSwipe.Result.TAKE, action(0f, 85f, expanded = true))
    }

    @Test fun neitherEdgeBelongsToTheDeck() {
        for (height in listOf(1920f,2340f,2416f)) {
            assertFalse(LockscreenGesturePolicy.middle(height * .08f, height, 3f))
            assertTrue(LockscreenGesturePolicy.middle(height * .52f, height, 3f))
            assertFalse(LockscreenGesturePolicy.middle(height * .92f, height, 3f))
        }
    }

    @Test fun foldedPullIsSymmetricAndReversible() {
        for (sign in listOf(1f,-1f)) {
            val pull = StackPull(0f, 3f, 24f, 450f, 0L, openDownward = true)
            assertEquals(.5f, pull.move(1f, 249f * sign, 160L), .001f)
            assertTrue(pull.finish(false, false))
            assertFalse(pull.finish(true, false))
            assertEquals(0f, pull.move(1f, -18f * sign, 320L), .001f)
            assertFalse(pull.finish(false, false))
        }
    }

    @Test fun downwardFlickOpensFoldedAndClosesExpanded() {
        for (start in listOf(0f, 1f)) {
            val pull = StackPull(start, 3f, 24f, 450f, 100L, openDownward = true)
            pull.move(1f, 115f, 132L)
            pull.move(1f, 115f, 150L)
            assertEquals(start == 0f, pull.finish(false, false))
        }
    }

    @Test fun resetToOriginalByOneUiCanBeReappliedButUnknownPositionsAreLeftAlone() {
        assertTrue(StackSwipe.known(700f,700f,130f))
        assertTrue(StackSwipe.known(130f,700f,130f))
        assertFalse(StackSwipe.known(300f,700f,130f))
        assertFalse(StackSwipe.known(Float.NaN,700f,130f))
    }
}
