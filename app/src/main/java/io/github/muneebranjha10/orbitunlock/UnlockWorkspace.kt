package io.github.muneebranjha10.orbitunlock

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.Matrix
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import io.github.muneebranjha10.orbitunlock.UnlockFlight.Kind
import java.util.Locale

/** Only the current page. Stop at a tile, never animate a widget's internal views. */
internal class UnlockWorkspace(
    private val root: View,
    private val cell: Class<*>?,
    private val includeOffscreen: Boolean = false,
    private val motionTrails: Boolean = true
) {
    private class Tile(val view: View, val kind: Kind, val x: Float, var y: Float) {
        val parent = view.parent
        val alpha = view.transitionAlpha
        val original = view.animationMatrix?.let { Matrix(it) }
        var sprite: UnlockSprite? = null
        lateinit var pose: UnlockFlight.Pose
    }

    private class Clip(val group: ViewGroup) {
        val children = group.clipChildren
        val padding = group.clipToPadding
    }

    private val tiles = ArrayList<Tile>()
    private val clips = LinkedHashMap<ViewGroup, Clip>()
    private val matrix = Matrix()
    private val area = Rect()
    private val base = IntArray(2)
    private val xy = IntArray(2)
    private val hiddenPages = LinkedHashMap<View,Float>()
    private val pages = ArrayList<View>()
    private val dockSurfaces = LinkedHashMap<View,Float>()
    private val pageCenters = ArrayList<Float>()
    private var progress = 0f

    // Descend from the resting layout, not the scaled screen rectangle.
    // Paging scroll matters, the transient zoom around the pager pivot does not.
    private fun center(v: View, horizontal: Boolean): Float {
        var result = if (horizontal) v.width * .5f else v.height * .5f
        var item = v
        while (item !== root) {
            val p = item.parent as? View ?: return Float.NaN
            result += if (horizontal) item.left - p.scrollX + item.translationX
                      else item.top - p.scrollY + item.translationY
            item = p
        }
        return result
    }

    private fun activePage(v: View): Boolean {
        if (v.width < width * .62f || v.height < height * .32f) return true
        val x = center(v,true)
        if (kotlin.math.abs(x - width*.5f) > width*.42f) {
            if (v.getGlobalVisibleRect(area)) hiddenPages[v] = v.transitionAlpha
            return false
        }
        if (v !in pages) {
            pages.add(v)
            pageCenters.add(x)
        }
        return true
    }
    private val width = root.width.toFloat()
    private val height = root.height.toFloat()

    private var started = false
    private var layerAdded = false
    private var layerFailed = false
    private val overlay = object : Drawable() {
        override fun draw(canvas: Canvas) {
            if (layerFailed || !canvas.isHardwareAccelerated) {
                layerFailed = true
                return
            }
            try {
                for (i in tiles.indices) {
                    val tile = tiles[i]
                    val sprite = tile.sprite ?: continue
                    if (!tile.view.isAttachedToWindow || tile.view.visibility != View.VISIBLE ||
                        tile.view.parent !== tile.parent) continue
                    val pose = tile.pose
                    val w = this@UnlockWorkspace.width
                    val h = this@UnlockWorkspace.height
                    var px = tile.x * w
                    var py = tile.y * h
                    // Reconcile custom layout translations with the real cell before handoff.
                    if (progress > .62f) {
                        val t = ((progress-.62f)/.32f).coerceIn(0f,1f)
                        val blend = t*t*(3f-2f*t)
                        tile.view.getLocationOnScreen(xy)
                        px += (xy[0]-base[0]+tile.view.width*.5f-px)*blend
                        py += (xy[1]-base[1]+sprite.pivotY-py)*blend
                    }
                    sprite.draw(canvas, pose, px + pose.dx*w, py + pose.dy*h,
                        this@UnlockWorkspace.width, this@UnlockWorkspace.height,
                        tile.alpha * tile.view.alpha)
                }
            } catch (_: Throwable) {
                layerFailed = true
            }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    fun prepare(): Boolean {
        if (width <= 0f || height <= 0f) return false
        root.getLocationOnScreen(base)
        scan(root)
        if (tiles.none { it.kind == Kind.ICON || it.kind == Kind.WIDGET ||
                (it.kind == Kind.DOCK && pages.isNotEmpty()) }) return false
        val dock = tiles.filter { it.kind == Kind.DOCK }.sortedBy { it.x }
        val icons = tiles.filter { it.kind == Kind.ICON }.sortedByDescending { it.y }
        val rows = ArrayList<Float>()
        val tolerance = (icons.map { it.view.height }.sorted().getOrNull(icons.size / 2)
            ?: 1) * .45f / height
        for (icon in icons) {
            if (rows.isEmpty() || rows.last() - icon.y > tolerance) rows.add(icon.y)
        }
        for (tile in tiles) {
            val row = if (tile.kind == Kind.ICON)
                rows.indexOfFirst { kotlin.math.abs(it - tile.y) <= tolerance } else 0
            val v = tile.view
            if (tile.kind == Kind.ICON || tile.kind == Kind.DOCK) {
                val sprite = UnlockSprite.record(v, tile.kind == Kind.ICON)
                tile.sprite = sprite
                if (sprite != null) tile.y += (sprite.pivotY - v.height * .5f) / height
            }
            val dockSlot = if (tile.kind == Kind.DOCK && dock.size == 2) 1 + dock.indexOf(tile) else -1
            tile.pose = UnlockFlight.Pose(tile.kind, tile.x, tile.y, row.coerceAtLeast(0), rows.size, dockSlot)
            if (tile.sprite != null) continue
            // Hotseat and grid parents normally clip icons at the row edge.
            var parent = tile.view.parent as? ViewGroup
            while (parent != null && parent !== root && !clips.containsKey(parent)) {
                clips[parent] = Clip(parent)
                parent = parent.parent as? ViewGroup
            }
        }
        return true
    }

    private fun visible(v: View) = v.visibility == View.VISIBLE && v.width > 0 && v.height > 0

    private fun name(v: View): String {
        val id = if (v.id == View.NO_ID) "" else runCatching {
            v.resources.getResourceEntryName(v.id)
        }.getOrDefault("")
        return (v.javaClass.simpleName + " " + id).lowercase(Locale.ROOT)
    }

    private fun isGrid(v: View) = cell?.isInstance(v) == true ||
        (v.javaClass.simpleName.endsWith("CellLayout") &&
            (v.javaClass.name.startsWith("com.honeyspace.") ||
                v.javaClass.name.startsWith("com.sec.android.app.launcher.")))

    private fun scan(v: View) {
        if (!visible(v) || tiles.size >= 96) return
        if (v.javaClass.simpleName == "PageIndicatorView") {
            add(v, Kind.INDICATOR)
            return
        }
        if (v.javaClass.simpleName == "QSBContainer") {
            add(v, Kind.WIDGET)
            return
        }
        if (v !is ViewGroup) return
        if (v !== root && v.height < height * .30f && v.width > width * .42f) {
            val id = name(v)
            val cy = center(v,false)/height
            val named = "hotseat" in id || "dock" in id || "favorite" in id
            val bottomRow = cy > .89f && v.height > height*.065f && v.height <= height*.155f &&
                v.width > width*.75f && v.childCount in 2..8 &&
                (0 until v.childCount).count {
                    val child = v.getChildAt(it)
                    visible(child) && child.width in (width*.12f).toInt()..(width*.55f).toInt() &&
                        child.height > height*.045f
                } >= 2
            if (cy >= .72f && (named || bottomRow)) {
                val count=tiles.size
                cells(v, true, 0)
                if (tiles.size > count) {
                    if (!isGrid(v)) dockSurfaces[v] = v.transitionAlpha
                    return
                }
            }
        }
        if (isGrid(v)) {
            val dock = v.height <= height * .2f && center(v,false) >= height * .86f
            if (!dock && !activePage(v)) return
            cells(v, dock, 0)
            return
        }
        for (i in 0 until v.childCount) scan(v.getChildAt(i))
    }

    private fun cells(group: ViewGroup, dock: Boolean, depth: Int) {
        for (i in 0 until group.childCount) {
            val v = group.getChildAt(i)
            if (!visible(v) || tiles.size >= 96) continue
            val id = name(v)
            if (!dock && isGrid(v) && !activePage(v)) continue
            val container = isGrid(v) || "shortcutsandwidgets" in id ||
                "celllayoutchildren" in id || "shortcut_and_widget" in id
            if (depth < 5 && v is ViewGroup && (container ||
                    (dock && v.width > width * .43f && v.width > v.height*1.65f && "widget" !in id))) {
                cells(v, dock, depth + 1)
            } else if ("pageindicator" in id) {
                add(v, Kind.INDICATOR)
            } else if (dock) {
                if (v.width <= width * .55f && v.height >= height * .035f) add(v, Kind.DOCK)
            } else if (v.height < height * .8f) {
                val widget = "widget" in id || v.width > width * .36f || v.height > height * .175f
                add(v, if (widget) Kind.WIDGET else Kind.ICON)
            }
        }
    }

    private fun add(v: View, kind: Kind) {
        if (!includeOffscreen && !v.getGlobalVisibleRect(area)) return
        val x = center(v,true)/width
        val y = center(v,false)/height
        if (x !in 0f..1f || y !in 0f..1f) return
        val role = when {
            kind == Kind.WIDGET && v.width > width * .62f && y > .70f && v.height < height*.14f -> Kind.BAR
            kind == Kind.ICON && y > .89f -> Kind.DOCK
            else -> kind
        }
        tiles += Tile(v, role, x, y)
    }

    fun start() {
        started = true
        for (clip in clips.values) {
            if (clip.children) clip.group.clipChildren = false
            if (clip.padding) clip.group.clipToPadding = false
        }
        if (tiles.any { it.sprite != null }) {
            overlay.setBounds(0, 0, root.width, root.height)
            root.overlay.add(overlay)
            layerAdded = true
        }
        frame(0f)
    }

    fun frame(fraction: Float) {
        check(!layerFailed && root.width.toFloat() == width && root.height.toFloat() == height)
        progress = fraction
        for (i in pages.indices) {
            check(kotlin.math.abs(center(pages[i],true)-pageCenters[i]) < width*.12f)
        }
        for ((page,_) in hiddenPages) page.transitionAlpha = 0f
        for ((surface,a) in dockSurfaces) {
            val t = ((fraction-.24f)/.22f).coerceIn(0f,1f)
            surface.transitionAlpha = a*t*t*(3f-2f*t)
        }
        if (fraction > .62f) root.getLocationOnScreen(base)
        for (i in tiles.indices) {
            val tile = tiles[i]
            val v = tile.view
            check(v.isAttachedToWindow && v.rootView === root.rootView &&
                v.parent === tile.parent && v.isShown)
            val pose = tile.pose
            pose.sample(fraction, motionTrails)
            if (tile.sprite != null) {
                v.transitionAlpha = 0f
                continue
            }
            matrix.setScale(pose.scale, pose.scale, v.width * .5f, v.height * .5f)
            matrix.postTranslate(pose.dx * width, pose.dy * height)
            tile.original?.let { matrix.preConcat(it) }
            v.setAnimationMatrix(matrix)
            v.transitionAlpha = tile.alpha * pose.alpha
        }
        if (layerAdded) overlay.invalidateSelf()
    }

    fun restore() {
        // Preparing may fail before any view property has been changed.
        if (!started) {
            for (tile in tiles) {
                runCatching { tile.sprite?.dispose() }
                tile.sprite = null
            }
            return
        }
        started = false
        for ((v,a) in hiddenPages) runCatching { v.transitionAlpha = a }
        for ((v,a) in dockSurfaces) runCatching { v.transitionAlpha = a }
        if (layerAdded) {
            runCatching { root.overlay.remove(overlay) }
            layerAdded = false
        }
        for (tile in tiles) {
            if (tile.sprite == null) runCatching { tile.view.setAnimationMatrix(tile.original) }
            runCatching { tile.sprite?.dispose() }
            tile.sprite = null
            runCatching { tile.view.transitionAlpha = tile.alpha }
        }
        for (clip in clips.values) {
            runCatching {
                clip.group.clipChildren = clip.children
                clip.group.clipToPadding = clip.padding
            }
        }
    }
}
