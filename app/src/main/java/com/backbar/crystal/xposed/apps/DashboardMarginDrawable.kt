package com.backbar.crystal.xposed.apps

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import com.backbar.crystal.xposed.apps.DashboardPhotoMargins.Box
import com.backbar.crystal.xposed.apps.DashboardPhotoMargins.Card
import com.backbar.crystal.xposed.apps.DashboardPhotoMargins.Frame

/** Decor overlay has no input/accessibility surface. Unlike a guessed side
 * stripe, this pass has no pixels over the interior of a translucent card.
 * Native controls and system bars always win. */
internal class DashboardMarginDrawable(private val paintWindowPhoto: (Canvas)->Unit) : Drawable(), DashboardPhotoMargins.PathSink {
    private val path = Path()
    private val arc = RectF()
    private val xy = IntArray(2)
    private val local = Rect()
    private var frame: Frame? = null
    private var holes: List<Box> = emptyList()

    fun update(root: View, list: ViewGroup, rootX: Int, rootY: Int, rows: List<Card>, protectedViews: (protect: (View)->Unit)->Unit) {
        if (bounds.width() != root.width || bounds.height() != root.height) setBounds(0,0,root.width,root.height)
        val insets = root.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or
                WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
        // Do not paint across a floating, unattached or differently transformed window.
        if (insets == null || !list.getLocalVisibleRect(local)) { publish(null, emptyList()); return }
        list.getLocationInWindow(xy)
        val x = xy[0]-rootX
        val y = xy[1]-rootY
        val safe = Box(insets.left,insets.top,root.width-insets.right,root.height-insets.bottom)
        // View.getLocalVisibleRect does not subtract this RecyclerView's
        // own clipToPadding. The visible children can be inset even when
        // their raw layout bounds and the list itself are both full width.
        val visible = Box(x+if (list.clipToPadding) maxOf(local.left,list.paddingLeft) else local.left,
            y+local.top,
            x+if (list.clipToPadding) minOf(local.right,list.width-list.paddingRight) else local.right,
            y+local.bottom)
        val next = DashboardPhotoMargins.frame(safe,visible,rows,root.resources.displayMetrics.density)
        if (next == null) { publish(null, emptyList()); return }
        val blocked = ArrayList<Box>()
        fun add(b: Box) { next.guard(b)?.let(blocked::add) }
        protectedViews { v ->
            if (v !== root && v.rootView === root && v.isShown && v.alpha>0 && v.width>0 && v.height>0) {
                v.getLocationInWindow(xy)
                val left = xy[0]-rootX
                val top = xy[1]-rootY
                add(Box(left,top,left+v.width,top+v.height))
            }
        }
        if (list.isVerticalScrollBarEnabled && (list.canScrollVertically(1) || list.canScrollVertically(-1))) {
            val left = list.verticalScrollbarPosition == View.SCROLLBAR_POSITION_LEFT ||
                    (list.verticalScrollbarPosition == View.SCROLLBAR_POSITION_DEFAULT && list.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            val width = list.scrollBarSize.coerceAtLeast(0)
            if (left) add(Box(x,visible.t,x+width,visible.b))
            else add(Box(x+list.width-width,visible.t,x+list.width,visible.b))
        }
        publish(next,blocked)
    }

    private fun publish(next: Frame?, blocked: List<Box>) {
        if (next == frame && blocked == holes) return
        frame = next
        holes = blocked
        path.rewind()
        if (next != null) DashboardPhotoMargins.trace(next,this)
        invalidateSelf()
    }

    override fun strip(box: Box) {
        path.addRect(box.l.toFloat(),box.t.toFloat(),box.r.toFloat(),box.b.toFloat(),Path.Direction.CW)
    }

    override fun wedge(cornerX: Float, cornerY: Float, startX: Float, startY: Float,
                      left: Float, top: Float, diameter: Float, angle: Float) {
        path.moveTo(cornerX,cornerY)
        path.lineTo(startX,startY)
        arc.set(left,top,left+diameter,top+diameter)
        path.arcTo(arc,angle,-90f,false)
        path.close()
    }

    override fun draw(canvas: Canvas) {
        val region = frame?.body ?: return
        val save = canvas.save()
        try {
            if (!canvas.clipRect(region.l,region.t,region.r,region.b) || !canvas.clipPath(path)) return
            for (h in holes) if (!canvas.clipOutRect(h.l,h.t,h.r,h.b)) return
            paintWindowPhoto(canvas)
        } finally { canvas.restoreToCount(save) }
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
