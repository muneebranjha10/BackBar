package com.backbar.crystal.xposed.navbar

/** Pure visual policy. Never consumes or alters a native MotionEvent. */
internal object SwipeVisualPolicy {
    private fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x*x*(3f - 2f*x)
    }

    fun appearance(distance: Float, density: Float): Float =
        if (!distance.isFinite() || !density.isFinite() || density <= 0f) 0f
        else smooth(distance / (12f*density))

    // Retire the floating edge with the disappearing keyguard content.
    // A reverse drag follows the same curve without a separate animator.
    fun remaining(distance: Float, height: Int): Float =
        if (!distance.isFinite() || height <= 0) 0f
        else 1f - smooth((distance / height - .10f) / .16f)

    // Retain contrast without painting over the refracted wallpaper.
    fun pillTint(style: Int, hasTexture: Boolean): Int = when {
        style !in 2..3 -> if (hasTexture) 147 else 255
        hasTexture && style == 2 -> 86
        hasTexture -> 40
        else -> 164
    }

    fun textureOpacity(ageMs: Long): Float =
        1f - smooth((ageMs.coerceAtLeast(0L) - 200L) / 300f)

    // During a shade resize the reported window can be only half a display.
    // Wait for a real bottom edge instead of relocating the pill to its center.
    fun reachesBottom(rootHeight: Int, origin: Int, displayHeight: Int, density: Float): Boolean =
        rootHeight > 0 && displayHeight > 0 && density.isFinite() && density > 0f &&
            rootHeight.toLong() + origin >= displayHeight - minOf(displayHeight*.18f,96f*density)

    // Nested child cancellation is not a cancellation of the originating
    // window's gesture. Ignore foreign cancellations and stale gestures.
    fun acceptEvent(down: Long, origin: String, eventDown: Long,
        source: String, cancel: Boolean): Boolean =
        down == eventDown && (!cancel || origin == source)
}
