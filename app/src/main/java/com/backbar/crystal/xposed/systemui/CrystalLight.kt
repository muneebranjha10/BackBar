package com.backbar.crystal.xposed.systemui

import kotlin.math.sqrt

/** Opacity of the existing wallpaper, independent of key/row opacity. */
internal object CrystalLight {
    const val KEY = .14f
    const val CARD = .89f

    // The last part of the spring has very little energy. Let the rim
    // stay luminous through the recoil, including a quick tap.
    fun intensity(energy: Float): Float {
        if (!energy.isFinite() || energy <= 0f) return 0f
        val x = energy.coerceAtMost(1f)
        return .65f * sqrt(x) + .35f * x
    }
}
