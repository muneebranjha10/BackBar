package com.backbar.crystal.data.source

import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class PreferenceChangesTest {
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
    @Test fun staleScopeCannotEnableHomeOrItsSecondaryProcesses() {
        val home = "com.sec.android.app.launcher"
        assertTrue(ReportContract.isHomeHost(home,null))
        assertTrue(ReportContract.isHomeHost(home,home))
        assertTrue(ReportContract.isHomeHost("android",home))
        assertTrue(ReportContract.isHomeHost("android","$home:search"))
        assertFalse(ReportContract.isHomeHost(ReportContract.BIXBY,ReportContract.BIXBY))
        assertFalse(ReportContract.isHomeHost("com.android.settings",null))
        assertFalse(ReportContract.isHomeHost("com.example.app","$home.other"))
    }
    @Test fun recoveryPresetDisablesLauncherEffects() {
        val values = RecommendedGlassPreset.values()
        assertEquals(false,values[PrefKeys.FLUID_UNLOCK])
        assertEquals(false,values[PrefKeys.LAUNCHER_POPUP])
    }
    @Test fun restartTargetsOnlySupportedScopedApps() {
        val home = "com.sec.android.app.launcher"
        val command = ReportContract.restartCommand(listOf(home, ReportContract.BIXBY, "com.example.other", "ignored; junk"))
        assertFalse(command.contains(home))
        assertTrue(command.contains(ReportContract.BIXBY))
        assertEquals("killall com.android.systemui",ReportContract.restartCommand(listOf(home)))
        assertFalse(command.contains("junk"))
        assertFalse(command.contains("com.example.other"))
        assertFalse(command.contains("com.android.settings"))
        assertEquals("killall com.android.systemui", ReportContract.restartCommand(emptyList()))
    }
}
