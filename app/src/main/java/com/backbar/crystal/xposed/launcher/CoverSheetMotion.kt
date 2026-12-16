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
        // Reference: the cover/handle moves out first; oversized icons
        // arrive in the final portion and settle after the sheet is gone.
        val reveal=(.82f-coveredFraction.coerceIn(0f,1f))/.82f
        // Keep the first large-icon pose through the end of the cover;
        // the remaining fly-in plays at its own normal speed after removal.
        return (smoothstep(reveal)*560f).toLong()
    }
    // Wallpaper and sheet use the same spatial phase in both directions.
    fun dragWallpaperAlpha(startFraction: Float, startAlpha: Float, fraction: Float): Float {
        if (!startFraction.isFinite() || !startAlpha.isFinite() || !fraction.isFinite()) return 0f
        return wallpaperAt(fraction)
    }
    /** A single, reversible spatial phase. No wallpaper pop on release. */
    fun wallpaperAt(fraction:Float):Float =
        if(!fraction.isFinite()) 0f else smoothstep((fraction-.36f)/.64f)
    fun settleWallpaperAlpha(startAlpha: Float, target: Float, time: Float): Float {
        if (!startAlpha.isFinite() || !target.isFinite() || !time.isFinite()) return 0f
        val start = startAlpha.coerceIn(0f,1f)
        val end = if (target>=1f) 1f else 0f
        // On closing, expose the clear moving lens early, rather than
        // carrying an opaque wallpaper nearly all the way offscreen.
        val p=if(end==0f) smoothstep(time/.82f) else smoothstep(time)
        return start+(end-start)*p
    }
    fun edgeOpacity(fraction: Float, wallpaperAlpha: Float): Float {
        if (!fraction.isFinite() || !wallpaperAlpha.isFinite()) return 0f
        return smoothstep(fraction/.035f)*(1f-smoothstep(wallpaperAlpha))
    }
    // Fade in the exposed-region shadow with gesture travel, not with a
    // full-screen overlay. No shadow when the cover is closed or settled.
    fun outsideDim(fraction:Float,wallpaperAlpha:Float):Float =
        if(!fraction.isFinite() || !wallpaperAlpha.isFinite()) 0f
        else .08f*smoothstep(fraction/.24f)*(1f-smoothstep(wallpaperAlpha))
    /** Clock belongs to the glass, not the wallpaper crossfade. */
    fun clockOpacity(fraction: Float): Float =
        if (!fraction.isFinite()) 0f else smoothstep(fraction/.10f)

    /** Reverse fly-in during committed opening; full icon pose at start. */
    fun hideTime(wallpaperAlpha: Float, duration: Long): Long {
        if (!wallpaperAlpha.isFinite() || duration<=0L) return duration.coerceAtLeast(0L)
        // Compress the long, nearly static spring tail into the first
        // quarter. The visible zoom/fade gets most of the release time.
        val a=wallpaperAlpha.coerceIn(0f,1f)
        val arrival=minOf(duration,560L)
        return if(a<.25f) (duration+(arrival-duration)*smoothstep(a/.25f)).toLong()
        else (arrival*(1f-smoothstep((a-.25f)/.75f))).toLong()
    }
    /** Monotone critically-damped-style settle, with bounded velocity
     * continuity at release. A slow drag stays exactly under the finger;
     * only the remaining distance is animated after release. */
    fun releaseDuration(distance:Float):Long =
        (480f+340f*kotlin.math.abs(distance).coerceIn(0f,1f)).toLong()
    fun releaseProgress(time:Float,distance:Float,velocity:Float,height:Float,duration:Long):Float {
        if(!time.isFinite())return 0f
        val t=time.coerceIn(0f,1f)
        if(t==0f || t==1f)return t
        val slope=if(distance.isFinite() && kotlin.math.abs(distance)>.001f &&
            velocity.isFinite() && height.isFinite() && height>0f)
            (velocity*duration/1000f/height/distance).coerceIn(0f,1.6f) else 0f
        return (t*t*(3f-2f*t)+slope*t*(1f-t)*(1f-t)).coerceIn(0f,1f)
    }
    // No oversized icons or independently timed fly-in on a transparent
    // cover. Home never becomes blank as the glass follows the finger.
    fun iconScale(wallpaperAlpha:Float):Float = 1f+.015f*smoothstep(wallpaperAlpha)
    fun dockOffset(wallpaperAlpha:Float):Float = .06f*smoothstep(wallpaperAlpha)
    private fun smoothstep(value: Float): Float {
        val x=value.coerceIn(0f,1f)
        return x*x*(3f-2f*x)
    }
    // An interrupted finger drag returns to its starting stable endpoint,
    // rather than unexpectedly dismissing the cover.
    fun cancelTarget(start:Float):Float = if(start.isFinite() && start>=.5f) 1f else 0f

    // A deliberate short pull should commit from either end of a tall phone.
    // A stationary tap on a fully opened sheet keeps it open.
    fun releaseTarget(start: Float, end: Float, velocity: Float, height: Float, density: Float): Float {
        if (!start.isFinite() || !end.isFinite() || !velocity.isFinite() ||
            !height.isFinite() || height <= 0f || !density.isFinite() || density <= 0f)
            return cancelTarget(start)
        if (kotlin.math.abs(velocity) > 650f * density) return target(end, velocity, density)
        val travel = (end - start) * height
        val threshold = minOf(88f * density, .15f * height)
        return when {
            travel >= threshold -> 1f
            travel <= -threshold -> 0f
            else -> cancelTarget(end)
        }
    }

    fun target(progress: Float, velocity: Float, density: Float): Float {
        if (!progress.isFinite() || !velocity.isFinite() || density <= 0f) return 0f
        return if (velocity > 650f*density) 1f else if (velocity < -650f*density) 0f
        else if (progress >= .42f) 1f else 0f
    }
}
