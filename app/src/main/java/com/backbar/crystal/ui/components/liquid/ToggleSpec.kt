package com.backbar.crystal.ui.components.liquid

/** Shared exact dimensions and optics for the Compose toggle and native adapter. */
internal object ToggleSpec {
    const val TRACK_W = 64f
    const val TRACK_H = 28f
    const val THUMB_W = 40f
    const val THUMB_H = 24f
    const val TRAVEL = 20f
    const val PADDING = 2f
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
}
