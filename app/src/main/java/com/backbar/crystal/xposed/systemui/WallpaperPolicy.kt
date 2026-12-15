package com.backbar.crystal.xposed.systemui

internal object WallpaperPolicy {
    // Repeated gesture samples and an occasional full-display cover have
    // different memory budgets, even at the same request interval.
    fun scale(width: Int, height: Int, cover: Boolean = false): Float {
        if (width <= 0 || height <= 0) return 0f
        val limit = if (cover) 2160f else 640f
        return minOf(1f, limit / maxOf(width, height))
    }

    fun refreshDue(justLocked: Boolean, elapsedMs: Long, hasPreview: Boolean,
                   frozenAfterUnlock: Boolean): Boolean {
        if (frozenAfterUnlock) return false
        if (justLocked) return true
        // The preview can be usable locally even if the launcher rejected
        // the JPEG. Avoid encoding and sending it again on every timer tick.
        return elapsedMs >= if (hasPreview) 10_000L else 1_000L
    }
}
