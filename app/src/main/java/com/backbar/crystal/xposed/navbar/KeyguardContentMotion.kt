package com.backbar.crystal.xposed.navbar

import android.view.View
import com.backbar.crystal.xposed.hook.field
import kotlin.math.abs

/**
 * Apply only the missing displacement to the actual Samsung clock/shortcut
 * containers. Native animation may already move them, so never double it.
 * Restore only translations that still belong to this effect.
 */
internal class KeyguardContentMotion {
    private data class Entry(val view: View, val startY: Float, var base: Float,
        var applied: Float = 0f)
    private val entries = ArrayList<Entry>(2)
    private val xy = IntArray(2)

    fun move(controller: Any, root: View, distance: Float) {
        if (!distance.isFinite() || distance <= 0f) { restore(); return }
        if (entries.isEmpty()) {
            val wrapper = controller.field("mKeyguardStatusBase")
            val clock = (wrapper.field("mClockContainer") as? View)
                ?: (wrapper.field("mFaceWidgetContainer") as? View)
            val shortcuts = controller.field("mKeyguardSecBottomArea") as? View
            for (v in listOfNotNull(clock, shortcuts).distinct()) {
                if (!v.isAttachedToWindow || !v.isShown || v.rootView !== root.rootView) continue
                v.getLocationOnScreen(xy)
                entries.add(Entry(v, xy[1].toFloat(), v.translationY))
            }
        }
        for (e in entries) {
            val v = e.view
            if (!v.isAttachedToWindow) continue
            // A native property write takes ownership of the baseline again.
            if (abs(v.translationY - (e.base + e.applied)) > .5f) {
                e.base = v.translationY
                e.applied = 0f
            }
            v.getLocationOnScreen(xy)
            val unmodifiedY = xy[1] - e.applied
            val needed = KeyguardSwipeGeometry.correction(e.startY, unmodifiedY, distance)
            e.applied = needed
            v.translationY = e.base + needed
        }
    }

    fun restore() {
        for (e in entries) {
            if (abs(e.view.translationY - (e.base + e.applied)) <= .5f)
                e.view.translationY = e.base
        }
        entries.clear()
    }
}
