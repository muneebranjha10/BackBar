package com.backbar.crystal.ui.components.liquid

/** Shared exact dimensions and optics for the Compose toggle and native adapter. */
internal object ToggleSpec {
    const val BLUE_ON = -8153160
    const val GREEN_ON = 0xFF30D158.toInt()
    fun trackOff(dark: Boolean) = if (dark) 0xFF59595E.toInt() else 0xFFC5C5C7.toInt()
    fun trackOn(dark: Boolean, green: Boolean) = when {
        !green -> BLUE_ON
        dark -> GREEN_ON
        else -> 0xFF34C759.toInt()
    }
    const val TRACK_W = 63f
    const val TRACK_H = 28f
    const val THUMB_W = 37f
    const val THUMB_H = 24f
    const val PADDING = 2f
    const val TRAVEL = TRACK_W - THUMB_W - 2f * PADDING
    const val PRESS_SCALE = 1.5f
    const val LENS_HEIGHT = 5f
    const val LENS_AMOUNT = 10f
    const val VELOCITY_DIVISOR = 50f
    const val VELOCITY_X = .75f
    const val VELOCITY_Y = .25f
    const val MAX_STRETCH = .2f
    const val TRACK_SCALE_X_START = 2f / 3f
    const val TRACK_SCALE_END = .75f
    const val VISIBLE_PRESS = .001f
    const val VALUE_DAMPING = 1f
    const val VALUE_STIFFNESS = 1000f
    const val VELOCITY_DAMPING = .5f
    const val VELOCITY_STIFFNESS = 300f
    const val PRESS_DAMPING = 1f
    const val PRESS_STIFFNESS = 1000f
    const val X_DAMPING = .6f
    const val Y_DAMPING = .7f
    const val SCALE_STIFFNESS = 250f
}
