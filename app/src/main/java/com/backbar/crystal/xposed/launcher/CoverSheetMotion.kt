package com.backbar.crystal.xposed.launcher

internal object CoverSheetMotion {
    fun progress(start: Float, delta: Float, height: Float): Float {
        if (!start.isFinite() || !delta.isFinite() || !height.isFinite() || height <= 0f)
            return 0f
        return (start + delta / height).coerceIn(0f, 1f)
    }
    /** A gesture advances the same fly-in timeline as the release animator. */
    fun revealTime(coveredFraction: Float): Long {
        if (!coveredFraction.isFinite()) return 0L
        return ((1f-coveredFraction.coerceIn(0f,1f))*420f).toLong()
    }
    fun target(progress: Float, velocity: Float, density: Float): Float {
        if (!progress.isFinite() || !velocity.isFinite() || density <= 0f) return 0f
        return if (velocity > 650f*density) 1f else if (velocity < -650f*density) 0f
        else if (progress >= .42f) 1f else 0f
    }
}
