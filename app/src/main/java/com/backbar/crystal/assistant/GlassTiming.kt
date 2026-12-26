package com.backbar.crystal.assistant

import kotlin.math.ceil
import kotlin.math.roundToInt

internal object GlassTiming {
    const val TARGET_HZ = 120f
    fun economical(lowRam: Boolean, cores: Int, totalBytes: Long, saving: Boolean) =
        lowRam || saving || cores in 1..4 || totalBytes in 1L..(4L shl 30)

    fun frameRate(light: Boolean) = if (light) 30f else TARGET_HZ
    fun retryStartup(elapsed: Long) = elapsed in 0L until 1600L
    fun leaseInterval(age: Long) = when {
        age < 250L -> 110L
        age < 700L -> 280L
        else -> 1200L
    }

    // drawingTime is the traversal's vsync timestamp. Both window layers
    // must sample the same phase regardless of which one draws first.
    fun frameTime(drawingTime: Long, now: Long) =
        if (drawingTime > 0L && now-drawingTime in 0L..100L) drawingTime else now

    // Stable during breathing, with overscan for rays below and beside the
    // lens. Allocate the larger answer region only while a card is present.
    fun width(short: Int, available: Int, width: Float): Int =
        minOf(available,ceil(short * maxOf(.68f,width+.14f)).toInt())
    fun height(short: Int, available: Int, top: Int, height: Float): Int =
        minOf(available,top + ceil(short * maxOf(.58f,height+.20f)).toInt())
    fun left(center: Float, width: Int, available: Int) =
        (center-width*.5f).roundToInt().coerceIn(0,(available-width).coerceAtLeast(0))
}
