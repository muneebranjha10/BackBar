package com.backbar.crystal.xposed.glass

/** Small, deterministic optical profiles shared by the software and GPU routes. */
internal object GlassFallback {
    // Surface frames can stop arriving mid-gesture. Give up the stale image rather
    // than fading available wallpaper out along with it.
    fun useLive(age: Long, haveStatic: Boolean): Boolean =
        age in 0L..(if (haveStatic) 240L else 499L)

    fun circleScale(depth: Float, light: Float): Float {
        val x = depth.coerceIn(0f,1f)
        val shoulder = (1f - x)*(1f - x)
        return 1.035f + .37f*shoulder + .055f*light.coerceIn(0f,1f)
    }

    /** Cover the window without stretching a tall or scrolling wallpaper. */
    fun cover(w: Int, h: Int, bitmapWidth: Int, bitmapHeight: Int): Float {
        if (minOf(w,h,bitmapWidth,bitmapHeight) <= 0) return 0f
        return maxOf(w.toFloat()/bitmapWidth,h.toFloat()/bitmapHeight)
    }
}
