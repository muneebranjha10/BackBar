package com.backbar.crystal.xposed.systemui

import kotlin.math.roundToInt

/** Only pixel geometry and device family. Never store button or input content. */
internal object PinLegibility {
    fun cell(width: Int, height: Int) = (minOf(width,height).coerceAtLeast(0) * .8f).roundToInt()

    fun fits(cell: Int, advance: Float, baseline: Int, top: Int, bottom: Int): Boolean =
        cell > 0 && advance.isFinite() && advance in 1f..cell.toFloat() &&
            bottom > top && baseline > 0 && baseline + top >= 0 && baseline + bottom <= cell

    fun lowerIcon(center: Int, iconHeight: Int, screenHeight: Int): Boolean =
        screenHeight > 0 && iconHeight in 1..(screenHeight / 4) &&
            center > screenHeight * .55f && center <= screenHeight

    fun fingerprintActive(option: Boolean?, enrolled: Boolean?): Boolean? =
        if (option == false || enrolled == false) false else option ?: enrolled

    // A lower optical reader may be in a separate Samsung window, so
    // sensorTop() can be null even when the visible affordance is present.
    // Keep the complete native emergency/recovery row at its stock location
    // whenever a reader is active or its state has not settled yet.
    fun footerTop(native: Int, proposed: Int, scanner: Boolean, option: Boolean?,
                  measured: Int?): Int =
        if (measured != null || (option ?: scanner)) native else maxOf(native,proposed)

    fun lowerRows(hardware: Boolean, active: Boolean?, target: Int?): Boolean =
        target == null && !(active ?: hardware)

    /** The Samsung unlock option, when available, takes precedence over
     * hardware presence. Never place a key over a real visible target. */
    fun keypadLimit(model: String, hardware: Boolean, option: Boolean?,
                    height: Int, available: Int, target: Int?): Int {
        val active = option ?: hardware
        val safe = limit(model, active, height, available, target)
        return if (active && height > 0) minOf(safe, (height * .76f).roundToInt()) else safe
    }

    /** The base S23 may expose only the external sensor window. Reserve
     * its lower band, even if no sensor target can be measured in System UI. */
    fun limit(model: String, hasScanner: Boolean, height: Int, available: Int,
              measuredTop: Int? = null): Int {
        // Use the space the device actually offers when its target is measurable.
        if (measuredTop != null && measuredTop in (height / 2 + 1) until height)
            return minOf(available, measuredTop)
        if (!hasScanner || !model.startsWith("SM-S911") || height <= 0) return available
        return minOf(available,(height * .732f).roundToInt())
    }
}
