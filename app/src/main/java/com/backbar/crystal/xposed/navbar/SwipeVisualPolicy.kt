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

    // The finger can travel the entire screen. The native keyguard lifecycle
    // owns dismissal, including the handoff to the PIN screen. Distance alone
    // must never hide either the pill or its glass edge while still on screen.
    fun remaining(distance: Float, height: Int): Float =
        if (distance.isFinite() && distance >= 0f && distance < height) 1f else 0f

    // Retain contrast without painting over the refracted wallpaper.
    fun pillTint(style: Int, hasTexture: Boolean): Int = when {
        style !in 2..3 -> if (hasTexture) 92 else 255
        hasTexture && style == 2 -> 62
        hasTexture -> 30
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

    // Android and Samsung may expose the same flags in different places.
    // Require a positive lock signal, an unoccluded screen, a known awake
    // state, and at least one explicit bouncer signal before drawing.
    fun eligible(bar: Int?, showing: Boolean?, occluded: Boolean?, transition: Boolean,
                 doze: Boolean?, panelPin: Boolean?, keyguardPin: Boolean?, otherPin: Boolean): Boolean =
        bar == 1 && showing == true && occluded == false && !transition && doze == false &&
            (panelPin == false || keyguardPin == false) &&
            panelPin != true && keyguardPin != true && !otherPin

    // Subtract only navigation pixels still inside the shade window.
    // Some Samsung builds already size the window above the buttons.
    fun reserve(mode: Int, navInset: Int, windowGap: Int, density: Float): Int {
        if (mode != 0 || !density.isFinite() || density <= 0f) return 0
        val buttons = navInset.takeIf { it > 0 } ?: (48f * density + .5f).toInt()
        return (minOf(buttons,(96f * density).toInt()) - windowGap.coerceAtLeast(0)).coerceAtLeast(0)
    }

    // The full-screen gesture margin is too large above a button strip
    // next to a low optical reader. Keep a small gap on the button side.
    fun margin(mode: Int, standard: Int, density: Float): Int =
        if (mode == 0 && density.isFinite() && density > 0f)
            minOf(standard, (3f*density + .5f).toInt().coerceAtLeast(1)) else standard
}

/** Intervals between edge draws, including pauses. This is not a GPU fence. */
internal class SwipeCadence {
    private var last = 0L
    private var sum = 0L
    var count = 0
        private set
    var slow = 0
        private set
    var longest = 0L
        private set
    val fps get() = if (sum == 0L) 0 else kotlin.math.round(1.0e9 * count / sum).toInt()

    fun record(now: Long, fast: Boolean) {
        val delta = now - last
        if (last != 0L && delta > 0L) {
            count++
            sum += delta
            longest = maxOf(longest,delta)
            if (delta > if (fast) 12_500_000L else 25_000_000L) slow++
        }
        last = now
    }

    fun reset() {
        last = 0L
        sum = 0L
        count = 0
        slow = 0
        longest = 0L
    }
}
