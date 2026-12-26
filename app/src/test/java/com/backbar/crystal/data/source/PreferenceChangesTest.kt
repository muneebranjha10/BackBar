package com.backbar.crystal.data.source

import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class PreferenceChangesTest {
    @Test fun backBarStyleIsIndependentOfLockSlider() {
        val style = com.backbar.crystal.domain.model.GlassLevel.BACK_BAR_STYLE
        val mapper = com.backbar.crystal.data.mapper.GlassPrefMapper
        assertEquals(0f, mapper.default(style), 0f)
        assertEquals(1f, style.max, 0f)
        assertEquals(PrefKeys.BACK_BAR_STYLE, mapper.key(style))
        assertNotEquals(PrefKeys.NAV_BAR_STYLE, mapper.key(style))
        assertTrue(com.backbar.crystal.data.mapper.SyncedPrefKeys.all.contains(mapper.key(style)))
    }
    @Test fun largePresetSchedulesOnlyOneFlush() {
        val changes = PreferenceChanges()
        val keys = RecommendedGlassPreset.values().keys
        assertTrue(keys.size > 100)
        assertEquals(1, keys.count { changes.enqueue(it) })
        assertEquals(keys.toList(), changes.drain())
    }
    @Test fun repeatedChangesKeepTheSingleKey() {
        val changes = PreferenceChanges()
        assertTrue(changes.enqueue("clock"))
        assertFalse(changes.enqueue("clock"))
        assertEquals(listOf("clock"), changes.drain())
        assertTrue(changes.enqueue("clock"))
    }
    @Test fun clearWinsOverPartialUpdates() {
        val changes = PreferenceChanges()
        assertTrue(changes.enqueue("clock"))
        assertFalse(changes.enqueue(null))
        assertFalse(changes.enqueue("slide"))
        assertNull(changes.drain())
        assertTrue(changes.enqueue(null))
        assertNull(changes.drain())
    }
    @Test fun homeEffectsOnlyRunInMainProcess() {
        val home = "com.sec.android.app.launcher"
        assertTrue(ReportContract.mainHome(home,home))
        assertFalse(ReportContract.mainHome(home,null))
        assertFalse(ReportContract.mainHome(home,"$home:search"))
        assertFalse(ReportContract.mainHome("android",home))
        assertTrue(ReportContract.APP_SCOPES.contains(home))
    }
    @Test fun restartTargetsOnlySupportedScopedApps() {
        val home = "com.sec.android.app.launcher"
        val command = ReportContract.restartCommand(listOf(home, "com.example.other", "ignored; junk"))
        assertTrue(command.contains(home))
        assertFalse(command.contains("junk"))
        assertFalse(command.contains("com.example.other"))
        assertFalse(command.contains("com.android.settings"))
        assertEquals("killall com.android.systemui", ReportContract.restartCommand(emptyList()))
    }
}
