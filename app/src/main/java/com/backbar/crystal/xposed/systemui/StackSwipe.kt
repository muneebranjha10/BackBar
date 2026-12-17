package com.backbar.crystal.xposed.systemui

import kotlin.math.abs

/** Decide once at the first movement past slop. No events are stored. */
internal object StackSwipe {
    enum class Result { WAIT, PASS, TAKE }

    fun decide(dx: Float, dy: Float, slop: Float, age: Long, timeout: Int,
               expanded: Boolean, pointers: Int): Result {
        if (!dx.isFinite() || !dy.isFinite() || !slop.isFinite() || slop <= 0f ||
            pointers != 1 || age < 0 || age >= timeout) return Result.PASS
        if (maxOf(abs(dx), abs(dy)) <= slop) return Result.WAIT
        if (abs(dy) <= abs(dx) || (expanded && dy < 0f)) return Result.PASS
        return Result.TAKE
    }

    // Snap back only values still owned by this layout. Samsung can
    // reapply a row's original bounds as its list layout settles.
    fun known(value: Float, assigned: Float, original: Float) =
        value.isFinite() && (value == assigned || value == original)
}
