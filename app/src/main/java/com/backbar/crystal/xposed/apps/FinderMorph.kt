package com.backbar.crystal.xposed.apps

// Native View adapter for Glasmio 0.1.7 GlasmioSearchTransition and
// GlasmioSearchToolbar (neoruaa, Apache-2.0). The keyboard stays in Finder.
internal object FinderMorph {
    // Closed form of the unit-mass, critically damped spring, stiffness 195.
    fun progress(ms: Long): Float {
        val t = kotlin.math.sqrt(195.0) * ms.coerceAtLeast(0L) / 1000.0
        val remaining = (1.0 + t) * kotlin.math.exp(-t)
        return if (remaining <= .001) 1f else (1.0 - remaining).toFloat()
    }
    fun text(p: Float) = ((p-.25f)/.45f).coerceIn(0f,1f)
    fun cancel(p: Float) = ((p-.35f)/.45f).coerceIn(0f,1f)
    fun width(full: Float, height: Float, p: Float): Float =
        full - (full - minOf(full,height)) * (1f-p.coerceIn(0f,1f))
}
