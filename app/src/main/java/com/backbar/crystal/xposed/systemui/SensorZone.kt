package com.backbar.crystal.xposed.systemui

/** Display pixels only. A biometric overlay may live outside the shade's view tree. */
internal data class SensorZone(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun covers(x: Float, y: Float, pad: Float) =
        x >= left - pad && x <= right + pad && y >= top - pad && y <= bottom + pad

    companion object {
        fun measured(w: Int, h: Int, left: Int, top: Int, right: Int, bottom: Int): SensorZone? {
            if (w <= 0 || h <= w || left < 0 || right > w || top <= h / 2 || bottom > h ||
                right - left !in 1..w/2 || bottom - top !in 1..h/4) return null
            return SensorZone(left,top,right,bottom)
        }

        fun samsung(w: Int, h: Int, distance: Int, size: Int): SensorZone? {
            if (distance !in 1..h || size !in 1..distance || size > w / 2) return null
            val left = (w - size) / 2
            return measured(w,h,left,h-distance,left+size,h-distance+size)
        }

        // A paused reader can resume without a layout pass. Do not lower the
        // keypad solely because the detection loop paused for a PIN challenge.
        fun reserve(option: Boolean?, listening: Boolean?) = option != false || listening == true
    }
}
