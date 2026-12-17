package com.backbar.crystal.xposed.systemui

/** Keep the native row content opaque. Only its background ink is attenuated. */
internal object StackMaterial {
    const val STOCK_INK = 68 // 27% ink, leaving light and detail from the live wallpaper.

    fun refresh(visible: Boolean, newlyVisible: Boolean, moving: Boolean,
                wasMoving: Boolean, poseChanged: Boolean) =
        visible && (newlyVisible || moving != wasMoving || (!moving && poseChanged))
}
