package com.backbar.crystal.xposed.systemui

/** Hardware capability is not the same as a successfully attached watcher. */
internal object ThermalWatchFallback {
    inline fun attach(status: () -> Boolean, battery: () -> Unit,
                      failed: (Throwable) -> Unit): Boolean {
        if (runCatching(status).onFailure(failed).getOrDefault(false)) return true
        battery()
        return false
    }
}
