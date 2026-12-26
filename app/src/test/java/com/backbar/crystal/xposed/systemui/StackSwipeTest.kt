package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class StackSwipeTest {
    @Test fun shorterArrivalsDoNotExposeRowsUnderTheFrontCard() {
        var bottom = StackMaterial.coveredBottom(0, 0f, -20f)
        assertEquals(-20f, bottom, 0f)
        bottom = StackMaterial.coveredBottom(1, bottom, 420f)
        bottom = StackMaterial.coveredBottom(2, bottom, 230f)
        assertEquals(420f, bottom, 0f)
        assertEquals(510f, StackMaterial.coveredBottom(3, bottom, 510f), 0f)
    }

    @Test fun wallpaperSamplingRequiresTimeAndTravelInEitherDirection() {
        assertFalse(StackMaterial.resample(47, 100f, 3f))
        assertFalse(StackMaterial.resample(200, 17f, 3f))
        assertTrue(StackMaterial.resample(48, -18f, 3f))
        assertTrue(StackMaterial.resample(48, 18f, 3f))
    }

    @Test fun outsideCardSwipesRespectUnlockAreaAndGestureSwitch() {
        assertTrue(StackSwipe.trackOutsideCard(1230f, 2340f, true))
        assertFalse(StackSwipe.trackOutsideCard(1230f, 2340f, false))
        for (y in listOf(0f, 1800f, 1890f, 2200f, Float.NaN))
            assertFalse(StackSwipe.trackOutsideCard(y, 2340f, true))
        assertFalse(StackSwipe.trackOutsideCard(0f, 0f, true))
    }

    @Test fun regroupingRequiresMatchingContainerAndBothRows() {
        for (mask in 0..7) {
            assertEquals(mask == 7, StackMaterial.linkedChild(
                mask and 1 != 0, mask and 2 != 0, mask and 4 != 0))
        }
    }

    @Test fun unsafeDeckNeverCancelsNativeDownwardSwipe() {
        assertFalse(StackSwipe.canHandoff(false, 95f, { false }, { error("no native down fallback") }))
        assertTrue(StackSwipe.canHandoff(false, -95f, { false }, { true }))
        assertTrue(StackSwipe.canHandoff(false, -95f, { true }, { error("deck already ready") }))
        assertFalse(StackSwipe.canHandoff(true, -95f, { error("expanded scroll is native") }, { false }))
        assertTrue(StackSwipe.canHandoff(true, 95f, { true }, { false }))
    }

    @Test fun alreadyConsumedGestureCanDrainAfterVisualReset() {
        val claim = StackTouchClaim()
        val originalWindow = Any()
        val anotherWindow = Any()
        assertFalse(claim.owns(originalWindow, 42))
        claim.claim(originalWindow, 42)
        // A quick settings toggle/keyguard transition may clear the visuals.
        // The terminal event of the already-cancelled stream still belongs to us.
        assertTrue(claim.owns(originalWindow, 42))
        assertFalse(claim.owns(anotherWindow, 42))
        assertFalse(claim.owns(originalWindow, 43))
        claim.clear()
        assertFalse(claim.owns(originalWindow, 42))
    }

    private fun action(dx: Float, dy: Float, age: Long = 34L, pointers: Int = 1) =
        StackSwipe.decide(dx, dy, 24f, age, 500, pointers)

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

    @Test fun expandedDeckYieldsToStockUnlessTheVerifiedListCanOpen() {
        assertFalse(StackSwipe.canHandoff(true, -85f, { true }, { false }))
        assertTrue(StackSwipe.canHandoff(true, -85f, { false }, { true }))
        assertTrue(StackSwipe.canHandoff(true, 85f, { true }, { false }))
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
