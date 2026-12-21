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
        assertEquals(StackSwipe.Result.TAKE, StackSwipe.decide(0f, -160f, 12f, 40, 500, 1))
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

    @Test fun longSwipeKeepsTheSameShellBetweenFirstAndLastFrame() {
        // The first frame builds the persistent shell. A 120-frame drag
        // does not discard the glass or switch to an opaque stale bitmap.
        // One recalibration at rest realigns the edge texture.
        var renders = 0
        for (frame in 0..121) {
            if (StackMaterial.refresh(true, frame == 0, frame in 1..120, true)) renders++
        }
        assertEquals(2, renders)
        assertTrue(StackMaterial.refresh(true, true, true, true)) // a rear card becomes visible
        assertFalse(StackMaterial.refresh(false, true, true, true))
        assertFalse(StackMaterial.refresh(true, false, false, false))
        assertTrue(StackMaterial.STOCK_INK in 1..80)
        assertTrue(StackMaterial.EDGE_OPACITY in .65f..0.85f && StackMaterial.TRANSMISSION in .50f..0.70f)
    }

    @Test fun smallNativeClipsDoNotMakeTheEntireGlassDisappear() {
        fun clip(t: Int, b: Int, height: Int = 240, rectBottom: Int = 240) =
            StackMaterial.clip(20, 0, 1050, rectBottom, 1080, 290, height, t, b)
        assertEquals(StackMaterial.Clip(0, 240), clip(0, 0))
        assertEquals(StackMaterial.Clip(1, 237), clip(1, 3))
        assertEquals(StackMaterial.Clip(1, 237), clip(1, 3, rectBottom = 237))
        assertTrue(StackMaterial.sameClip(clip(0, 0), clip(1, 1), 3))
        assertFalse(StackMaterial.sameClip(clip(0, 0), clip(50, 0), 3))
        assertFalse(StackMaterial.sameClip(clip(0, 0), null, 3))
        for (top in 0..239) assertEquals(StackMaterial.Clip(top, 240), clip(top, 0))
        assertNull(clip(240, 0))
        assertNull(clip(30, 221))
        assertNull(clip(-1, 0))
        assertNull(clip(0, 0, 0))
        assertNull(StackMaterial.clip(-1, 0, 1050, 240, 1080, 290, 240, 0, 0))
    }

    @Test fun crossfadingOemBackgroundsKeepJustOneEligibleGlassOwner() {
        val main = StackMaterial.Layer.MAIN
        val effect = StackMaterial.Layer.EFFECT
        val none = StackMaterial.Layer.NONE
        // Alpha and clipping are proven by the *same* candidate rules used
        // for attenuation. No checking the presence of a drawable alone.
        assertEquals(0, StackMaterial.alpha(0, 255, 1f))
        assertEquals(0, StackMaterial.alpha(255, 0, 1f))
        assertEquals(0, StackMaterial.alpha(255, null, 0f))
        assertEquals(128, StackMaterial.alpha(255, null, .5f))
        assertEquals(effect, StackMaterial.owner(0, 255, main))
        assertEquals(main, StackMaterial.owner(255, 0, effect))
        assertEquals(none, StackMaterial.owner(0, 0, effect))
        var owner = main
        for (fade in 0..255) {
            owner = StackMaterial.owner(255 - fade, fade, owner)
            assertNotEquals(none, owner)
            val effective = if (owner == main) 255 - fade else fade
            assertTrue("One background remains visibly coated", effective >= 121)
        }
        assertEquals(effect, owner)
        repeat(20) {
            owner = StackMaterial.owner(131, 124, owner)
            assertEquals(effect, owner)
            owner = StackMaterial.owner(124, 131, owner)
            assertEquals(effect, owner)
        }
    }
}
