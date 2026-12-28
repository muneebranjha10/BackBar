package com.backbar.crystal.xposed.notifications

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.xposed.systemui.NotificationSpring
import org.junit.Assert.*
import org.junit.Test

class StackGeometryTest {
    @Test fun stackIsOptInAndIsolatedFromRetiredHomeSetting() {
        assertFalse(GlassPrefMapper.default(GlassToggle.STACK_NOTIFICATIONS))
        assertEquals(PrefKeys.LOCK_DECK, GlassPrefMapper.key(GlassToggle.STACK_NOTIFICATIONS))
        assertTrue(SyncedPrefKeys.all.contains(PrefKeys.LOCK_DECK))
        assertFalse(SyncedPrefKeys.all.contains(PrefKeys.STACK_NOTIFICATIONS))
        assertNotEquals(PrefKeys.IOS_NOTIFICATION_CENTER, PrefKeys.LOCK_DECK)
    }

    @Test fun rearStripsTaperUntilExpanded() {
        assertEquals(0, StackGeometry.inset(0,1000,0f))
        assertEquals(32, StackGeometry.inset(1,1000,0f))
        assertEquals(64, StackGeometry.inset(2,1000,0f))
        assertEquals(0, StackGeometry.inset(2,1000,1f))
    }

    @Test fun twoRearPeeksSurviveUnequalHeights() {
        val heights = listOf(201, 380, 164, 244, 195)
        var previousBottom = 0f
        for ((i, h) in heights.withIndex()) {
            val y = StackGeometry.top(i, 201f, h.toFloat(), 500f, 0f, 3f, 0f)
            val cut = StackGeometry.reveal(i, y, previousBottom, h)
            assertEquals(listOf(201, 48, 48, 0, 0)[i], h - cut)
            previousBottom = y + h
        }
        assertEquals(797f, previousBottom, 0f)
    }

    @Test fun nativeGeometryIsRestoredAtSpringEnd() {
        val heights = listOf(75, 154, 69, 112)
        val tops = listOf(8f, 91f, 253f, 330f)
        var lastWidth = 0f
        for (step in 0..100) {
            val progress = NotificationSpring.progress(step / 100f)
            var previous = 0f
            for ((i, h) in heights.withIndex()) {
                val y = StackGeometry.top(i, 75f, h.toFloat(), 353f, tops[i], 1f, progress)
                val cut = StackGeometry.reveal(i, y, previous, h)
                assertTrue(cut in 0..h)
                assertTrue(y + cut >= previous - .001f)
                if (step == 100) {
                    assertEquals(tops[i], y, .001f)
                    assertEquals(0, cut)
                    assertEquals(1f, StackGeometry.scale(i, progress), 0f)
                }
                previous = y + h
            }
            val width = StackGeometry.scale(2, progress)
            assertTrue(width in lastWidth..1f)
            lastWidth = width
        }
    }

    @Test fun capacityReservesEveryGapAndCapsAtFive() {
        assertEquals(0, StackGeometry.capacity(151f, 152f, 2f))
        assertEquals(1, StackGeometry.capacity(319f, 152f, 2f))
        assertEquals(2, StackGeometry.capacity(320f, 152f, 2f))
        assertEquals(5, StackGeometry.capacity(6000f, 152f, 2f))
    }

    @Test fun invalidMetricsKeepNativeRows() {
        assertEquals(0, StackGeometry.capacity(Float.NaN, 50f, 2f))
        assertEquals(0, StackGeometry.capacity(100f, 50f, 0f))
        assertEquals(1f, StackGeometry.scale(2, Float.NaN), 0f)
        assertEquals(79f, StackGeometry.top(2, 10f, 10f, Float.NaN, 79f, 2f, 0f), 0f)
        assertEquals(79f, StackGeometry.top(2, 10f, 10f, 37f, 79f, 0f, 0f), 0f)
    }

    private fun card(y: Float, usable: Boolean = true) = StackGeometry.Slot(y, y + 100f, usable)

    @Test fun clippedRearRowDoesNotCancelVisiblePair() {
        val deck = listOf(card(0f), card(108f), card(216f, false))
        assertEquals(0..1, StackGeometry.stableRun(deck, 1f))
        assertEquals(1..2, StackGeometry.stableRun(listOf(card(0f, false), card(108f), card(216f)), 1f))
    }

    @Test fun neverFoldAcrossIneligibleRowsOrOverlappingCards() {
        assertTrue(StackGeometry.stableRun(listOf(card(0f), card(108f, false), card(216f)), 1f).isEmpty())
        assertTrue(StackGeometry.stableRun(listOf(card(0f), card(90f)), 1f).isEmpty())
        assertTrue(StackGeometry.stableRun(listOf(card(0f), card(195f)), 1f).isEmpty())
        assertTrue(StackGeometry.stableRun(listOf(card(0f), card(Float.NaN)), 1f).isEmpty())
        assertTrue(StackGeometry.stableRun(listOf(card(0f)), 3f).isEmpty())
    }

    @Test fun largestContiguousRunWinsWithinSection() {
        val slots = listOf(card(0f), card(105f), card(300f), card(410f), card(520f))
        assertEquals(2..4, StackGeometry.stableRun(slots, 2f))
    }

    @Test fun overlappedShelfDoesNotVetoTwoClearCardsAboveIt() {
        val slots = listOf(card(0f), card(107f), card(214f, false), card(219f, false), card(219f, false))
        assertEquals(0..1, StackGeometry.stableRun(slots, 1f))
        assertTrue(StackGeometry.stableRun(listOf(card(0f), card(107f), card(198f, false)), 1f).isEmpty())
    }

    @Test fun skipTheEntireOverlapAndRejectInvalidOrder() {
        val tall = StackGeometry.Slot(0f, 320f, false)
        val rows = listOf(tall, card(20f), card(126f), card(232f), card(338f), card(444f))
        assertEquals(4..5, StackGeometry.stableRun(rows, 1f))
        assertTrue(StackGeometry.stableRun(listOf(card(0f), card(108f), card(2f)), 1f).isEmpty())
        assertTrue(StackGeometry.stableRun(listOf(card(0f), StackGeometry.Slot(108f,108f,true)), 1f).isEmpty())
    }

    @Test fun foldingMixedHeightsAtPhoneDensitiesKeepsBackCardsBelowTheFront() {
        val random = kotlin.random.Random(405)
        for (density in listOf(1f, 2.625f, 3f, 3.5f, 4f)) repeat(40) {
            val heights = List(random.nextInt(2, 9)) { (density * random.nextInt(48, 166)).toInt() }
            var top = 0f
            val native = heights.map { h -> top.also { top += h + random.nextInt(0, 16) * density } }
            val end = native.last() + heights.last()
            val anchor = end - heights.first() - StackGeometry.depth(heights.lastIndex) * StackGeometry.STEP_DP * density
            for (frame in 0..60) {
                val open = frame / 60f
                var bottom = 0f
                for ((i, h) in heights.withIndex()) {
                    val y = StackGeometry.top(i, heights.first().toFloat(), h.toFloat(), anchor,
                        native[i], density, open)
                    val cut = StackGeometry.reveal(i, y, bottom, h)
                    assertTrue(cut in 0..h)
                    assertTrue(y + cut >= bottom - .002f)
                    assertTrue(y + h <= end + .002f)
                    bottom = y + h
                    if (frame == 60) assertEquals(native[i], y, .002f)
                }
            }
        }
    }
}
