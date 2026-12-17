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

    // Unknown enrollment is conservative: never reclaim a possibly occupied sensor area.
    fun reserveFingerprint(hasHardware: Boolean, enrolled: Boolean?): Boolean =
        hasHardware && enrolled != false

    /** Move the complete footer downward only within its measured native parent.
     * Do not reserve the old footer location after relocating it. */
    fun footerTop(original: Int, height: Int, parentBottom: Int, emergencyCenter: Int?,
                  screenHeight: Int, reserveSensor: Boolean): Int {
        if (reserveSensor || emergencyCenter == null || height <= 0 ||
            screenHeight <= 0 || original < 0 || parentBottom - height < original) return original
        val requested = original + (screenHeight * .933f).roundToInt() - emergencyCenter
        return requested.coerceIn(original, parentBottom - height)
    }

    /** The base S23 may expose only the external sensor window. Reserve
     * its lower band, even if no sensor target can be measured in System UI. */
    fun limit(model: String, hasScanner: Boolean, height: Int, available: Int): Int {
        if (!hasScanner || !model.startsWith("SM-S911") || height <= 0) return available
        return minOf(available,(height * .732f).roundToInt())
    }
}
