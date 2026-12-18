package com.backbar.crystal.xposed.systemui

internal object PinMaterialPolicy {
    fun canDecorate(phonePanel: Boolean, portrait: Boolean, keys: Int, verified: Boolean) =
        phonePanel && portrait && keys == 10 && verified
}
