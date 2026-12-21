package com.backbar.crystal.xposed.launcher

import android.graphics.Matrix
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.xposed.launcher.UnlockFlight.Kind
import java.util.Locale

/** Only the current page. Stop at a tile, never animate a widget's internal views. */
internal class UnlockWorkspace(private val root: View, private val cell: Class<*>?) {
    private class Tile(val view: View, val kind: Kind, val x: Float, val y: Float) {
        var changed = false
        val original = view.animationMatrix?.let { Matrix(it) }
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
    private val width = root.width.toFloat()
    private val height = root.height.toFloat()

    fun prepare(): Boolean {
        if (width <= 0f || height <= 0f) return false
        root.getLocationOnScreen(base)
        scan(root)
        if (tiles.none { it.kind != Kind.INDICATOR }) return false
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
            tile.pose = UnlockFlight.Pose(tile.kind, tile.x, tile.y, row.coerceAtLeast(0), rows.size)
            // Hotseat and grid parents normally clip icons at the row edge.
            var parent = v.parent as? ViewGroup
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
            if ("hotseat" in id || "dock" in id || "favorite" in id) {
                v.getLocationOnScreen(xy)
                if (xy[1] - base[1] + v.height * .5f >= height * .72f) {
                    cells(v, true, 0)
                    return
                }
            }
        }
        if (isGrid(v)) {
            v.getLocationOnScreen(xy)
            val dock = v.height <= height * .2f && xy[1] - base[1] >= height * .77f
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
            val container = isGrid(v) || "shortcutsandwidgets" in id ||
                "celllayoutchildren" in id || "shortcut_and_widget" in id
            if (depth < 5 && v is ViewGroup && (container ||
                    (dock && v.width > width * .43f && "widget" !in id))) {
                cells(v, dock, depth + 1)
            } else if ("pageindicator" in id) {
                add(v, Kind.INDICATOR)
            } else if (dock) {
                if (v.width < width * .43f) add(v, Kind.DOCK)
            } else if (v.height < height * .8f) {
                val widget = "widget" in id || v.width > width * .36f || v.height > height * .175f
                add(v, if (widget) Kind.WIDGET else Kind.ICON)
            }
        }
    }

    private fun add(v: View, kind: Kind) {
        if (!v.getGlobalVisibleRect(area)) return
        v.getLocationOnScreen(xy)
        val x = (xy[0] - base[0] + v.width * .5f) / width
        val y = (xy[1] - base[1] + v.height * .5f) / height
        if (x in 0f..1f && y in 0f..1f) tiles += Tile(v, kind, x, y)
    }

    fun start() {
        for (clip in clips.values) {
            if (clip.children) clip.group.clipChildren = false
            if (clip.padding) clip.group.clipToPadding = false
        }
        frame(0f)
    }

    fun frame(fraction: Float) {
        check(root.width.toFloat() == width && root.height.toFloat() == height)
        for (i in tiles.indices) {
            val tile = tiles[i]
            val v = tile.view
            if (!v.isAttachedToWindow) continue
            val pose = tile.pose
            pose.sample(fraction)
            matrix.setScale(pose.scale, pose.scale, v.width * .5f, v.height * .5f)
            matrix.postTranslate(pose.dx * width, pose.dy * height)
            tile.original?.let { matrix.preConcat(it) }
            // The launcher owns visibility, including during interruption.
            // Never replace a live tile with a copy or save a transient alpha.
            tile.changed = true
            v.setAnimationMatrix(matrix)
        }
    }

    fun restore() {
        for (tile in tiles) {
            if (tile.changed) runCatching { tile.view.setAnimationMatrix(tile.original) }
        }
        for (clip in clips.values) {
            runCatching {
                clip.group.clipChildren = clip.children
                clip.group.clipToPadding = clip.padding
            }
        }
    }
}
