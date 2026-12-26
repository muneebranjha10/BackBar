package com.backbar.crystal.assistant

/** Detect only the compact One UI paragraph followed by its five feedback icons.
 * Dimensions are in the small local layout probe, never in display pixels. */
internal object ReplyRows {
    const val WIDTH = 280
    data class Bounds(val top: Int, val bottom: Int)

    fun find(pixels: IntArray, height: Int, width: Int = WIDTH): Bounds? {
        if (height !in 52..300 || width !in WIDTH..960 || pixels.size < width * height) return null
        val rows = mutableListOf<Bounds>()
        fun bright(x: Int, y: Int): Boolean {
            val c = pixels[y * width + x]
            return c ushr 24 >= 100 && (c shr 16 and 255) > 112 &&
                (c shr 8 and 255) > 112 && (c and 255) > 112
        }
        // Ignore corner highlights and the little grabber in the top gutter.
        for (y in 14 until height-4) {
            var hits = 0
            for (x in 9 until width-9) if (bright(x,y)) hits++
            if (hits < 2) continue
            val last = rows.lastOrNull()
            if (last == null || y-last.bottom > 2) rows.add(Bounds(y,y+1))
            else rows[rows.lastIndex] = Bounds(last.top,y+1)
            if (rows.size > 14) return null
        }
        rows.removeAll { it.bottom-it.top <= 2 }
        if (rows.size < 2) return null
        fun occupied(x: Int, row: Bounds) = (row.top until row.bottom).any { bright(x,it) }
        val footer = rows.removeAt(rows.lastIndex)
        val gap = footer.top - rows.last().bottom
        if (gap !in 8..36 || footer.bottom-footer.top !in 6..19) return null
        val clusters = mutableListOf<IntRange>()
        for (x in 9 until width-9) {
            if (!occupied(x,footer)) continue
            val last = clusters.lastOrNull()
            if (last == null || x-last.last > 4) clusters.add(x..x)
            else clusters[clusters.lastIndex] = last.first..x
        }
        if (clusters.size != 5 || clusters.any { it.last-it.first !in 5..18 } ||
            clusters.zipWithNext().any { (a,b) -> b.first-a.first !in 16..30 } ||
            !(clusters.first().first >= width/2 || clusters.last().last <= width/2)) return null
        if (rows.first().top !in 14..40 || rows.any { row ->
                row.bottom-row.top !in 4..20 ||
                    (9..34).none { occupied(it,row) } && (width-35..width-10).none { occupied(it,row) }
            }) return null
        return Bounds(rows.first().top,rows.last().bottom)
    }
}
