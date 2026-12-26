package com.backbar.crystal.xposed.systemui

internal object WallpaperPolicy {
    // Distinguish shared and dedicated images even when their IDs coincide.
    fun sourceId(lock: Int, home: Int): Int? = when {
        lock > 0 -> lock
        lock == -1 && home > 0 -> -home
        else -> null
    }

    // A dedicated lock wallpaper can be reported as a service on Samsung.
    // Always try its actual file. A missing ID alone is insufficient to
    // substitute the home image if a separate lock service is active.
    fun sharedLock(lockId: Int, systemId: Int, dedicatedService: Boolean) =
        lockId == -1 && systemId > 0 && !dedicatedService

    fun allowGlass(enabled: Boolean, dozing: Boolean, pin: Boolean, cards: Boolean, pill: Boolean) =
        enabled && !dozing && (pin || cards || pill)

    fun sameRequest(epoch: Long, request: Long, owner: Int, user: Int, active: Boolean) =
        epoch == request && owner == user && user >= 0 && active

    // A wallpaper broadcast can precede both the new file and its first frame.
    fun retryDelay(attempt: Int): Long? = when (attempt) {
        0 -> 250L
        1 -> 650L
        2 -> 1500L
        3 -> 3000L
        else -> null
    }

    // An idle lens can use the last valid lock texture until it is replaced.
    // Gesture captures and launcher previews still require a fresh frame.
    fun usableFrame(age: Long, sameSource: Boolean, idleLens: Boolean): Boolean =
        sameSource && age >= 0L && (idleLens || age <= 1000L)

    fun sameTexture(verified: Int?, tracked: Int, owner: Int, user: Int): Boolean =
        verified != null && verified != 0 && verified != Int.MIN_VALUE &&
            verified == tracked && owner == user && user >= 0

    fun keepTracker(sourceId: Int, lockId: Int, sameUser: Boolean): Boolean =
        sameUser && lockId > 0 && sourceId == lockId

    // Repeated gesture samples and an occasional full-display cover have
    // different memory budgets, even at the same request interval.
    fun scale(width: Int, height: Int, cover: Boolean = false): Float {
        if (width <= 0 || height <= 0) return 0f
        val limit = if (cover) 2160f else 640f
        return minOf(1f, limit / maxOf(width, height))
    }

    fun refreshDue(justLocked: Boolean, elapsedMs: Long, hasPreview: Boolean,
                   frozenAfterUnlock: Boolean, publishedStatic: Boolean = false): Boolean {
        if (frozenAfterUnlock) return false
        if (justLocked) return true
        // A successfully delivered static image only needs a periodic
        // republish to recover if Android evicts the receiving provider.
        if (hasPreview && publishedStatic) return elapsedMs >= 60_000L
        // The preview can be usable locally even if the launcher rejected
        // the JPEG. Avoid encoding and sending it again on every timer tick.
        return elapsedMs >= if (hasPreview) 10_000L else 1_000L
    }
}

/** Lock wallpaper textures are shared by all keys and notification backgrounds.
 * Only charge for a continuous copy on a confirmed local animation engine. */
internal object LiveGlassPolicy {
    const val PERIOD = 96L
    const val RETRY = 600L
    // Names from One UI's ImageWallpaper.IntegratedEngine.mSubEngine.
    fun animated(renderer: String?) = when (renderer) {
        "com.android.systemui.wallpaper.engines.video.VideoEngine",
        "com.android.systemui.wallpaper.engines.gif.GifEngine",
        "com.android.systemui.wallpaper.engines.theme.AnimatedEngine",
        "com.android.systemui.wallpaper.engines.theme.MotionEngine",
        "com.android.systemui.wallpaper.engines.multipack.TransitionEngine" -> true
        else -> false
    }

    fun <T> choose(photo: T?, picked: Boolean, tracked: T?, surface: T?, moving: Boolean, verifiedStatic: Boolean = false): T? {
        // An automatic preview must never stand in for the selected static photo.
        if (picked) return photo
        if (moving) return surface ?: tracked
        // Only accept the current lock engine or a same-user file with a stable ID.
        // Old previews, live snapshots and unrelated home images stay excluded.
        return if (verifiedStatic) tracked ?: photo else null
    }

    fun refresh(picked: Boolean, moving: Boolean, missing: Boolean, visible: Boolean) =
        visible && !picked && (moving || missing)

    fun active(screenOn: Boolean, doze: Boolean, enabled: Boolean, visible: Boolean,
               age: Long, user: Int, current: Int?) =
        screenOn && !doze && enabled && visible && age in 0L..1500L &&
            user >= 0 && current == user
}
