package com.backbar.crystal.ui.settings

import com.backbar.crystal.domain.model.GlassToggle.*
import org.junit.Assert.*
import org.junit.Test

class StudioPageTest {
    @Test fun everyEffectHasOneDestination() {
        val expected = setOf(IOS_NAV_BAR, FACE_UNLOCK_MOTION, PIN_KEY_MOTION, FLUID_UNLOCK,
            IOS_LOCKSCREEN_GESTURES, STACK_NOTIFICATIONS,
            PHONE_TABS, CLOCK_TABS, VOICEMAIL_TAB, BACK_GESTURE, SWITCHES, SEARCH_BARS, CHARGING_RIPPLE, BIXBY_GLASS, ASSISTANT_LIGHT,
            LAUNCHER_POPUP, INSTALLER_DIALOGS)
        assertTrue(STACK_NOTIFICATIONS in EffectGroup.LOCK.effects)
        val mapped = EffectGroup.entries.flatMap { it.effects.asList() }
        assertEquals(expected, mapped.toSet())
        assertEquals(expected.size, mapped.size)
    }

    @Test fun eachListRetainsItsOwnScrollPositionKey() {
        val pages = StudioTab.entries.flatMap { tab ->
            EffectGroup.entries.map { StudioPage(tab, it) }
        }
        assertEquals(5, pages.map { it.key }.distinct().size)
        for (tab in StudioTab.entries) {
            val keys = pages.filter { it.tab == tab }.map { it.key }.distinct()
            assertEquals(if (tab == StudioTab.EFFECTS) 2 else 1, keys.size)
        }
        assertEquals(5, pages.map { it.order }.distinct().size)
    }
}
