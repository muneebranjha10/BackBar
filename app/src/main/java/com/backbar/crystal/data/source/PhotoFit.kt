package com.backbar.crystal.data.source

internal object PhotoFit {
    fun resize(w: Int, h: Int): Float {
        require(w > 0 && h > 0)
        return minOf(1f, 2560f / maxOf(w, h), kotlin.math.sqrt(3_200_000f / w / h))
    }

    fun cover(w: Int, h: Int, width: Int, height: Int): Float {
        require(minOf(w,h,width,height) > 0)
        return maxOf(width.toFloat() / w, height.toFloat() / h)
    }
}
