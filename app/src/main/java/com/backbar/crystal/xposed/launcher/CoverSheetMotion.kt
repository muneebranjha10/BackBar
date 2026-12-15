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
    // Wallpaper opacity is independent of sheet position. Even a drag
    // all the way to the bottom is transparent until an opening release.
    fun dragWallpaperAlpha(startFraction: Float, startAlpha: Float, fraction: Float): Float {
        if (!startFraction.isFinite() || !startAlpha.isFinite() || !fraction.isFinite()) return 0f
        val travel = kotlin.math.abs(fraction.coerceIn(0f,1f)-startFraction.coerceIn(0f,1f))
        return startAlpha.coerceIn(0f,1f) * (1f-smoothstep(travel/.28f))
    }
    fun settleWallpaperAlpha(startAlpha: Float, target: Float, time: Float): Float {
        if (!startAlpha.isFinite() || !target.isFinite() || !time.isFinite()) return 0f
        val start = startAlpha.coerceIn(0f,1f)
        val end = if (target>=1f) 1f else 0f
        return start+(end-start)*smoothstep(time)
    }
    fun edgeOpacity(fraction: Float, wallpaperAlpha: Float): Float {
        if (!fraction.isFinite() || !wallpaperAlpha.isFinite()) return 0f
        return smoothstep(fraction/.035f)*(1f-smoothstep(wallpaperAlpha))
    }
    private fun smoothstep(value: Float): Float {
        val x=value.coerceIn(0f,1f)
        return x*x*(3f-2f*x)
    }
    fun target(progress: Float, velocity: Float, density: Float): Float {
        if (!progress.isFinite() || !velocity.isFinite() || density <= 0f) return 0f
        return if (velocity > 650f*density) 1f else if (velocity < -650f*density) 0f
        else if (progress >= .42f) 1f else 0f
    }
}
