package com.backbar.crystal.xposed.glass

import android.graphics.Bitmap
import android.graphics.Rect

data class BackdropFrame(
    val bitmap: Bitmap,
    val screenRect: Rect,
    val scale: Float,
    val blurred: Bitmap? = null,
    val blurRadius: Float = 0f,
    val capturedAt: Long = 0L,
    val token: Any? = null
) {
    companion object {
        /** A local wallpaper surface may be larger than the visible display. */
        fun cover(bitmap: Bitmap, x: Int, y: Int, width: Int, height: Int, at: Long): BackdropFrame? {
            if (bitmap.isRecycled) return null
            val scale = GlassFallback.cover(width,height,bitmap.width,bitmap.height)
            if (scale <= 0f) return null
            val w = kotlin.math.ceil(bitmap.width.toDouble()*scale).toInt().coerceAtLeast(width)
            val h = kotlin.math.ceil(bitmap.height.toDouble()*scale).toInt().coerceAtLeast(height)
            val left = x + (width-w)/2
            val top = y + (height-h)/2
            return BackdropFrame(bitmap,Rect(left,top,left+w,top+h),1f/scale,capturedAt=at)
        }
    }
}
