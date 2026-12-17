package com.backbar.crystal.xposed.systemui

internal object StackHostState {
    // Android STATUS_BAR_STATE_KEYGUARD is 1. Shade (0), locked shade (2)
    // and unknown are not the lock-screen stack.
    inline fun isKeyguard(host: Int?, sameWindowPanel: () -> Int?): Boolean =
        (host ?: sameWindowPanel()) == 1
}
