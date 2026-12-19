package com.backbar.crystal.xposed.systemui

import java.lang.ref.WeakReference
import kotlin.math.abs

/** Decide once at the first movement past slop. No events are stored. */
internal object StackSwipe {
    enum class Result { WAIT, PASS, TAKE }

    fun trackOutsideCard(y: Float, height: Float, gestures: Boolean): Boolean =
        gestures && y.isFinite() && height.isFinite() && height > 0f &&
            y >= .27f * height && y < .76f * height

    fun decide(dx: Float, dy: Float, slop: Float, age: Long, timeout: Int, pointers: Int): Result {
        if (!dx.isFinite() || !dy.isFinite() || !slop.isFinite() || slop <= 0f ||
            pointers != 1 || age < 0 || age >= timeout) return Result.PASS
        if (maxOf(abs(dx), abs(dy)) <= slop) return Result.WAIT
        if (abs(dy) <= abs(dx)) return Result.PASS
        return Result.TAKE
    }

    // Never cancel One UI for a laid-out-but-unsafe deck. Upward swipes
    // may still use the platform's own verified locked notification list.
    inline fun canHandoff(expanded: Boolean, dy: Float, readyDeck: () -> Boolean,
                          nativeList: () -> Boolean): Boolean {
        if (!dy.isFinite() || dy == 0f) return false
        return if (dy > 0f) readyDeck()
        else if (expanded) nativeList()
        else readyDeck() || nativeList()
    }

    // Snap back only values still owned by this layout. Samsung can
    // reapply a row's original bounds as its list layout settles.
    fun known(value: Float, assigned: Float, original: Float) =
        value.isFinite() && (value == assigned || value == original)
}

/** Keep ownership independent of view/gesture animation cleanup. */
internal class StackTouchClaim {
    private var window = WeakReference<Any>(null)
    private var time = Long.MIN_VALUE

    fun claim(owner: Any, downTime: Long) {
        window = WeakReference(owner)
        time = downTime
    }

    fun owns(owner: Any, downTime: Long) = time == downTime && window.get() === owner

    fun clear() {
        window.clear()
        time = Long.MIN_VALUE
    }
}
