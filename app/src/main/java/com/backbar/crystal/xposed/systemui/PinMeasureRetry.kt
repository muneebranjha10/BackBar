package com.backbar.crystal.xposed.systemui

/** A decorative keypad fit can fail before One UI finishes measuring.
 * Allow short animation-frame probes, then only a few native layout retries.
 * A new visible panel or a changed viewport gets a new budget. */
internal class PinMeasureRetry {
    private var frameTries = 0
    private var layoutTries = 0

    fun afterIncompleteMeasure() = frameTries < 6 && ++frameTries <= 6

    fun afterLayout(waiting: Boolean, layoutChanged: Boolean) =
        waiting && layoutChanged && layoutTries < 3 && ++layoutTries <= 3

    fun reset() {
        frameTries = 0
        layoutTries = 0
    }
}
