package com.backbar.crystal.xposed.systemui

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.abs

/** Align the native controls inside the space already allocated to Samsung.
 * View translations keep the projected button and its hit area together.
 * Never extend the keypad over the reserved fingerprint or emergency area.
 */
internal class PinPanelFit {
    private val shifts = mutableMapOf<View, Float>()
    private val columns = mutableMapOf<View, Float>()

    fun restore() {
        for ((v, value) in shifts) if (v.translationY == value) v.translationY = 0f
        shifts.clear()
        for ((v, value) in columns) if (v.translationX == value) v.translationX = 0f
        columns.clear()
    }

    fun fit(panel: ViewGroup, grid: LinearLayout, rows: List<LinearLayout>) {
        val window = panel.rootView
        if (window.height <= window.width || grid.width < window.width * .55f ||
            grid.height == 0 || rows.any { it.translationY != 0f || it.scaleY != 1f ||
                it.animation != null || it.height <= 0 || it.parent !== grid }) return
        // Compute resting positions, excluding Samsung's entrance translation.
        var y = 0
        var x = 0
        var ancestor: View = grid
        while (ancestor !== window) {
            val parent = ancestor.parent as? View ?: return
            if (ancestor.scaleX != 1f || ancestor.scaleY != 1f || ancestor.rotation != 0f) return
            y += ancestor.top - parent.scrollY
            x += ancestor.left - parent.scrollX
            ancestor = parent
        }
        if (abs(x + grid.width * .5f - window.width * .5f) > .05f * window.width) return
        val top = y.toFloat()
        val bottom = top + grid.height
        val offsets = PinReference.rowOffsets(window.height.toFloat(),
            rows.map { top + it.top + it.height * .5f }, rows.map { it.height.toFloat() },
            top, bottom) ?: return
        // An in-display sensor may be rendered by another window. The bounds
        // above are always respected. Also defer to a visible in-panel icon.
        val origin = IntArray(2)
        window.getLocationOnScreen(origin)
        val pos = IntArray(2)
        for (name in listOf("udfps_lockscreen_fp", "udfps_animation_view", "udfps_keyguard_fp_bg",
                "fingerprint_icon", "keyguard_fingerprint_icon")) {
            val id = systemId(panel, name)
            if (id == 0) continue
            val icon = window.findViewById<View>(id) ?: continue
            if (!icon.isShown || icon.height == 0) continue
            icon.getLocationOnScreen(pos)
            val iconTop = pos[1] - origin[1]
            if (iconTop < bottom && iconTop + icon.height > top) return
        }
        for ((i, row) in rows.withIndex()) {
            // Leave the mixed delete/enter row in Samsung's handedness.
            if (i < 3) centerColumns(row, x + row.left, window.width)
            if (abs(offsets[i]) < 1f) continue
            shifts[row] = offsets[i]
            row.translationY = offsets[i]
        }
    }

    private fun centerColumns(row: LinearLayout, left: Int, width: Int) {
        if (row.childCount != 3 || row.translationX != 0f) return
        val children = List(3) { row.getChildAt(it) }.sortedBy { it.left }
        if (children.any { it.translationX != 0f || it.scaleX != 1f ||
                it.animation != null || it.visibility != View.VISIBLE }) return
        val offsets = PinReference.columnOffsets(width.toFloat(), left.toFloat(), (left + row.width).toFloat(),
            children.map { left + it.left + it.width * .5f }, children.map { it.width.toFloat() }) ?: return
        children.forEachIndexed { i, v ->
            if (abs(offsets[i]) >= 1f) {
                columns[v] = offsets[i]
                v.translationX = offsets[i]
            }
        }
    }

    companion object {
        // These are IDs in the installed System UI APK, unavailable in
        // LiquidBar's R class and different across One UI builds.
        @SuppressLint("DiscouragedApi")
        fun systemId(panel: View, name: String): Int =
            runCatching { panel.resources.getIdentifier(name, "id", "com.android.systemui") }
                .getOrDefault(0)
    }
}
