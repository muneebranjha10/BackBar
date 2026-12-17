package com.backbar.crystal.xposed.systemui

import org.junit.Assert.*
import org.junit.Test

class ThermalWatchFallbackTest {
    @Test fun supportedAndRegisteredStatusWatcherDoesNotRegisterBattery() {
        assertTrue(ThermalWatchFallback.attach(
            status = { true },
            battery = { error("preferred watcher already attached") },
            failed = { error("unexpected status failure") }
        ))
    }

    @Test fun refusedStatusRegistrationStillInstallsTheBatteryWatcher() {
        val refusal = IllegalStateException("OEM rejected status listener")
        var fallbacks = 0
        var errors = 0
        assertFalse(ThermalWatchFallback.attach(
            status = { throw refusal },
            battery = { fallbacks++ },
            failed = { assertSame(refusal, it); errors++ }
        ))
        assertEquals(1, fallbacks)
        assertEquals(1, errors)
        assertFalse(ThermalWatchFallback.attach(
            status = { false },
            battery = { fallbacks++ },
            failed = { error("lack of a hardware API is not an exception") }
        ))
        assertEquals(2, fallbacks)
    }
}
