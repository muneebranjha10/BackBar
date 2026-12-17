package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.ui.settings.PreviewSurface
import com.backbar.crystal.xposed.notifications.StackGeometry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NotificationStackPreviewTest {
    @Test fun stackPreviewBuildsTwoDistinctRowsAndBurstUpdatesWithoutClearing() = runBlocking {
        val buttons = PreviewSurface.STACK
        val activeIds = linkedSetOf<Int>()
        var updateCount = 0
        suspend fun press(n: Int) = buttons.deliver(n,
            post = { id, _ ->
                assertTrue(buttons.owns(id))
                assertFalse(PreviewSurface.BANNER.owns(id))
                activeIds += id
                updateCount++
            },
            pause = { assertTrue(activeIds.isNotEmpty()) },
            remove = { id ->
                activeIds.remove(id)
                assertTrue("a running deck must not blink off", activeIds.size >= 2)
            })
        press(buttons.initialCount)
        assertEquals(2, activeIds.size)
        val original = activeIds.toSet()
        press(12)
        assertEquals(14, updateCount)
        assertEquals(3, activeIds.size)
        assertTrue(activeIds.containsAll(original))
        press(buttons.initialCount)
        assertEquals(original, activeIds)
        assertEquals(1, PreviewSurface.BANNER.initialCount)
    }

    @Test fun quietChannelMayPostButBlockedAppAndChannelMayNot() {
        for (importance in 1..5) assertTrue(PreviewSurface.allowed(true, importance))
        assertFalse(PreviewSurface.allowed(true, 0))
        assertFalse(PreviewSurface.allowed(false, 4))
        assertFalse(PreviewSurface.allowed(true, null))
    }

    @Test fun panelOnlyKeyguardCanFoldExpandCollapseWithoutReplacingRows() {
        assertTrue(StackHostState.isKeyguard(null) { 1 })
        assertFalse(StackHostState.isKeyguard(null) { null })
        assertFalse(StackHostState.isKeyguard(null) { 2 })
        assertFalse(StackHostState.isKeyguard(0) { error("explicit shade must win") })
        assertFalse(StackHostState.isKeyguard(2) { error("locked shade is not keyguard") })
        val d = 3f
        val slots = listOf(StackGeometry.Slot(500f, 680f, true), StackGeometry.Slot(692f, 876f, true))
        val ids = StackGeometry.stableRun(slots, d)
        assertEquals(0..1, ids)
        val deck = StackPlacement.fit(2340, 0, 2340, 1802, slots[0].top, 180, slots[1].bottom, 2, null, d)!!
        assertTrue(LockscreenGesturePolicy.middle(1120f, 2340f, d))
        assertEquals(StackSwipe.Result.TAKE, StackSwipe.decide(0f, -160f, 12f, 40, 500, false, 1))
        fun drag(from: Float, dy: Float): Boolean {
            val pull = StackPull(from, d, 12f, 320f, 20L, openDownward = true)
            pull.move(0f, dy, 100L)
            return pull.finish(false, false)
        }
        assertTrue(drag(0f, -320f))
        assertFalse(drag(1f, 320f))
        fun top(open: Float) = StackGeometry.top(1, 180f, 184f, deck.front, slots[1].top + deck.offset, d, open)
        assertTrue(StackGeometry.reveal(1, top(0f), deck.front + 180f, 184) > 0)
        assertEquals(0, StackGeometry.reveal(1, top(1f), slots[0].bottom + deck.offset, 184))
        assertEquals(0..1, StackGeometry.stableRun(slots, d))
    }

    @Test fun longSwipeReusesTheBackgroundBetweenFirstAndLastFrame() {
        // Modes read by Row.apply: new -> 120 drag/settle frames -> settled.
        // Native view geometry may move on every frame, without forcing a
        // new glass display list or a 12dp jump in its wallpaper sample.
        var renders = 0
        var prior = false
        for (frame in 0..121) {
            val moving = frame in 1..120
            if (StackMaterial.refresh(true, frame == 0, moving, prior, true)) renders++
            prior = moving
        }
        assertEquals(3, renders)
        assertTrue(StackMaterial.refresh(true, true, true, true, true)) // rear card newly exposed
        assertFalse(StackMaterial.refresh(false, true, true, false, true))
        assertFalse(StackMaterial.refresh(true, false, false, false, false))
        assertTrue(StackMaterial.STOCK_INK in 1..80)
    }
}
