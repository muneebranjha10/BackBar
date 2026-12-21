package com.backbar.crystal.xposed.systemui

import kotlin.math.abs
import kotlin.math.roundToInt

/** Visual-only policy for two Samsung drawables covering one real card. */
internal object StackMaterial {
    enum class Layer { NONE, MAIN, EFFECT }

    // Three native references must agree. During a regroup, stale children
    // fall back to their own Samsung rendering immediately.
    fun linkedChild(containerOwner: Boolean, summaryContainer: Boolean, childOwner: Boolean) =
        containerOwner && summaryContainer && childOwner

    const val STOCK_INK = 30
    const val COINCIDENT_INK = 13
    // Keep the live wallpaper visible through the sampled glass layer.
    const val EDGE_OPACITY = .76f
    const val TRANSMISSION = .62f

    data class Clip(val top: Int, val bottom: Int)

    fun clip(left: Int, top: Int, right: Int, bottom: Int, width: Int,
             height: Int, actualHeight: Int, clipTop: Int, clipBottom: Int): Clip? {
        if (left < 0 || right <= left || right > width || top < 0 || bottom <= top ||
            bottom > height || clipTop < 0 || clipBottom < 0) return null
        val maxHeight = if (actualHeight < 0) height else minOf(height, actualHeight)
        val visibleTop = maxOf(top, clipTop)
        val visibleBottom = minOf(bottom, maxHeight - clipBottom)
        return if (visibleTop < visibleBottom) Clip(visibleTop, visibleBottom) else null
    }

    fun sameClip(main: Clip?, effect: Clip?, tolerance: Int): Boolean =
        main != null && effect != null && tolerance >= 0 &&
            abs(main.top - effect.top) <= tolerance && abs(main.bottom - effect.bottom) <= tolerance

    fun alpha(stock: Int, hostAlpha: Int?, viewAlpha: Float): Int {
        if (!viewAlpha.isFinite() || viewAlpha <= 0f) return 0
        val ink = minOf(stock.coerceIn(0, 255), hostAlpha?.takeIf { it in 0..255 } ?: 255)
        return (ink * viewAlpha.coerceAtMost(1f)).roundToInt()
    }

    fun owner(main: Int, effect: Int, previous: Layer): Layer = when {
        main <= 0 -> if (effect > 0) Layer.EFFECT else Layer.NONE
        effect <= 0 -> Layer.MAIN
        // Keep one layer through a native crossfade. A small fluctuation
        // near equal alpha must not make both display lists take turns.
        previous == Layer.MAIN && main + 12 >= effect -> Layer.MAIN
        previous == Layer.EFFECT && effect + 12 >= main -> Layer.EFFECT
        main >= effect -> Layer.MAIN
        else -> Layer.EFFECT
    }

    // A short arriving card can be entirely behind an earlier tall card.
    fun coveredBottom(index: Int, previous: Float, bottom: Float) =
        if (index == 0) bottom else maxOf(previous, bottom)

    fun resample(elapsed: Long, distance: Float, density: Float) =
        elapsed >= 48L && abs(distance) >= 6f * density

    fun refresh(visible: Boolean, newlyVisible: Boolean, moving: Boolean, poseChanged: Boolean) =
        visible && (newlyVisible || (!moving && poseChanged))
}
