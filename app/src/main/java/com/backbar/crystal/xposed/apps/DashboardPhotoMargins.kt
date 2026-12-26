package com.backbar.crystal.xposed.apps

import kotlin.math.ceil
import kotlin.math.min

/**
 * Visible *negative space* only, in decor coordinates. One UI can paint an opaque
 * margin above both the RecyclerView background and the window background. Do
 * not infer a margin from a phone model or paint outside the app's safe bounds.
 */
internal object DashboardPhotoMargins {
    data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
        val w get() = r-l
        val h get() = b-t
        fun intersects(o: Box) = l < o.r && r > o.l && t < o.b && b > o.t
        fun intersection(o: Box) = Box(maxOf(l,o.l),maxOf(t,o.t),minOf(r,o.r),minOf(b,o.b))
            .takeIf { it.w > 0 && it.h > 0 }
    }
    data class Card(val bounds: Box, val radius: Float, val top: Boolean, val bottom: Boolean)
    data class Frame(val body: Box, val strips: List<Box>, val ends: List<Card>) {
        /** Native content wins if a target overlaps even the bounding box of a
         * corner wedge. Interior controls do not need any additional clipping. */
        fun guard(box: Box): Box? {
            val part = box.intersection(body) ?: return null
            if (strips.any { it.intersects(part) }) return part
            for (card in ends) {
                val p = card.bounds
                if (!p.intersects(part)) continue
                val n = ceil(card.radius).toInt()
                if (((part.l < p.l+n) || (part.r > p.r-n)) &&
                    ((card.top && part.t < p.t+n) || (card.bottom && part.b > p.b-n))) return part
            }
            return null
        }
    }

    // Both the display and the JVM regression test consume the same path
    // commands. Each exterior wedge is the area *outside* a quarter circle.
    interface PathSink {
        fun strip(box: Box)
        fun wedge(cornerX: Float, cornerY: Float, startX: Float, startY: Float,
                  left: Float, top: Float, diameter: Float, angle: Float)
    }

    fun trace(frame: Frame, to: PathSink) {
        for (box in frame.strips) to.strip(box)
        for (card in frame.ends) {
            val l=card.bounds.l.toFloat(); val t=card.bounds.t.toFloat()
            val r=card.bounds.r.toFloat(); val b=card.bounds.b.toFloat()
            val n=card.radius; val d=2*n
            if (card.top) {
                to.wedge(l,t,l+n,t,l,t,d,-90f)
                to.wedge(r,t,r,t+n,r-d,t,d,0f)
            }
            if (card.bottom) {
                to.wedge(l,b,l,b-n,l,b-d,d,180f)
                to.wedge(r,b,r-n,b,r-d,b-d,d,90f)
            }
        }
    }

    fun frame(safe: Box, visibleList: Box, rows: List<Card>, density: Float): Frame? {
        if (!density.isFinite() || density <= 0 || safe.w <= 0 || safe.h <= 0) return null
        val band = visibleList.intersection(safe) ?: return null
        val body = Box(safe.l, band.t, safe.r, band.b)
        val visible = rows.filter { it.bounds.w > 0 && it.bounds.h > 0 && it.bounds.intersects(band) }
        if (visible.isEmpty()) return null
        // Never expand an inset/two-pane list into the remainder of the screen.
        val limit = min(ceil(32f*density).toInt(), (safe.w*.10f).toInt())
        if (band.l-safe.l > limit || safe.r-band.r > limit) return null
        // Use outermost visible card, not one unusually narrow row. A list may
        // itself be inset, or be full width with horizontally inset children.
        val l = maxOf(band.l,visible.minOf { it.bounds.l })
        val r = minOf(band.r,visible.maxOf { it.bounds.r })
        if (l-safe.l !in 0..limit || safe.r-r !in 0..limit || r<=l) return null
        val strips = ArrayList<Box>(2)
        if (l>safe.l) strips += Box(safe.l,body.t,l,body.b)
        if (r<safe.r) strips += Box(r,body.t,safe.r,body.b)
        val ends = visible.filter { (it.top || it.bottom) && it.radius > 0 &&
            it.radius.isFinite() && it.radius<=min(it.bounds.w,it.bounds.h)*.5f }
        if (strips.isEmpty() && ends.isEmpty()) return null
        return Frame(body,strips,ends)
    }
}
