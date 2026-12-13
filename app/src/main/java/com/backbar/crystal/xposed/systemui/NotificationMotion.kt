package com.backbar.crystal.xposed.systemui

/** Continuous, low-amplitude liquid expansion. Never changes native row visibility. */
internal object NotificationMotion {
    fun scale(t: Float, from: Float, entering: Boolean, horizontal: Boolean): Float {
        val p = t.coerceIn(0f, 1f)
        if (entering) {
            val peak = if (horizontal) 1.035f else 1.025f
            val split = .72f
            return if (p <= split) {
                val q = p / split
                val ease = 1f - (1f-q)*(1f-q)*(1f-q)
                from + (peak-from)*ease
            } else {
                val q = (p-split)/(1f-split)
                peak + (1f-peak)*q*q*(3f-2f*q)
            }
        }
        // Return to a native-compatible near-full-size endpoint: OEM handles disappearance.
        val end = if (horizontal) .90f else .92f
        val ease = p*p*(3f-2f*p)
        return from + (end-from)*ease
    }
}
