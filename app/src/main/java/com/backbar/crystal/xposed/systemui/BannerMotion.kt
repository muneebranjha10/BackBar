package com.backbar.crystal.xposed.systemui

import kotlin.math.*

/** Rate-limit only the decorative entrance. Never queue or delay a notification. */
internal class BannerMotion {
    private var last = -1L
    fun start(now: Long): Boolean {
        if (now < 0) return false
        val quiet = last < 0 || now < last || now - last >= 460L
        last = now
        return quiet
    }

    companion object {
        const val DURATION = 510L
        fun spring(t: Float): Float {
            if (!t.isFinite() || t >= 1f) return 1f
            if (t <= 0f) return 0f
            val x = t * 9f
            return (1f - exp(-.74f*x) * (cos(x) + .74f*sin(x))).coerceIn(0f, 1.11f)
        }
        fun width(style: Int, f: Float): Float {
            val start = when (style) { 1 -> .56f; 2 -> .21f; 3 -> .39f; else -> .91f }
            return start + (1f - start)*spring(f)
        }
        fun canExpand(privateVisible: Boolean, grouped: Boolean, expanded: Boolean,
                      editing: Boolean, enabledButton: Boolean) =
            privateVisible && !grouped && !expanded && !editing && enabledButton
    }
}
