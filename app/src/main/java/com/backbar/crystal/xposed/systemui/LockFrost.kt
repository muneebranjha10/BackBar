package com.backbar.crystal.xposed.systemui

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Bounded, wallpaper-only samples. Keep even a square texture below 56 KiB. */
internal object LockFrost {
    const val PACKAGE = "com.samsung.android.wallpaper.live"
    const val GEOMETRY = "com.miui.miwallpaper.geometry"
    const val GEOMETRY_SERVICE = "$GEOMETRY.superwallpaper.GeometrySuperWallpaper"

    fun provider(pkg: String?, service: String?): String? = when {
        pkg == PACKAGE -> PACKAGE
        pkg == GEOMETRY && service == GEOMETRY_SERVICE -> GEOMETRY
        else -> null
    }

    // Only keep frames within one visible wallpaper session. Invalidation
    // on screen off, user, selected photo or service change takes priority.
    fun current(age: Long, sameSession: Boolean) = sameSession && age in 0L..1600L

    const val UI = "com.android.systemui"
    const val ACTION = "com.backbar.crystal.action.LOCK_FROST"
    const val REQUEST = 1
    const val RESULT = 2
    const val PERIOD = 100L
    const val TIMEOUT = 500L
    private const val PIXELS = 14_000

    data class Grid(val w: Int, val h: Int)
    fun grid(w: Int, h: Int): Grid? {
        if (w !in 24..16384 || h !in 24..16384) return null
        val scale = minOf(1.0,176.0/maxOf(w,h),sqrt(PIXELS.toDouble()/w/h))
        val x = (w*scale).roundToInt().coerceAtLeast(1)
        val y = minOf((h*scale).roundToInt(), PIXELS/x)
        return if (valid(x,y,x*y)) Grid(x,y) else null
    }
    fun valid(w: Int, h: Int, count: Int) =
        w in 16..176 && h in 16..176 && count in 1..PIXELS && count == w*h

    fun eligible(lock: Boolean, preview: Boolean, visible: Boolean, primary: Boolean,
                 active: Boolean) = lock && !preview && visible && primary && active
    fun accepts(uid: Int, expected: Int, ticket: Int, sent: Int, age: Long) =
        expected > 0 && uid == expected && ticket > 0 && ticket == sent && age in 0L..TIMEOUT

    // Two separable binomial passes diffuse high-frequency detail without
    // using the device's cross-window blur implementation. O(pixel count).
    fun soften(pixels: IntArray, w: Int, h: Int) {
        require(valid(w,h,pixels.size))
        val tmp = IntArray(pixels.size)
        repeat(2) {
            for (i in pixels.indices) {
                val x = i % w
                tmp[i] = mix(pixels[if (x == 0) i else i-1],pixels[i],
                    pixels[if (x == w-1) i else i+1])
            }
            for (i in pixels.indices) {
                pixels[i] = mix(tmp[if (i < w) i else i-w],tmp[i],
                    tmp[if (i >= tmp.size-w) i else i+w])
            }
        }
    }

    private fun mix(a: Int,b: Int,c: Int): Int {
        val rb = ((a and 0xff00ff) + 2*(b and 0xff00ff) + (c and 0xff00ff) + 0x020002) ushr 2
        val g = ((a and 0xff00) + 2*(b and 0xff00) + (c and 0xff00) + 0x0200) ushr 2
        return -0x1000000 or (rb and 0xff00ff) or (g and 0xff00)
    }
}
