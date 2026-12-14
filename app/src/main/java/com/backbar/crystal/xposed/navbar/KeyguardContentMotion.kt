package com.backbar.crystal.xposed.navbar

import android.view.View
import com.backbar.crystal.xposed.hook.field
import kotlin.math.abs

/**
 * Capture baselines on DOWN, before Samsung's gesture animator runs.
 * Own only additive translation and a temporary visual alpha correction
 * while the locked-screen swipe is being previewed. Restore native values
 * before the actual unlock / credential transition.
 */
internal class KeyguardContentMotion {
    private data class Entry(val view: View, val startY: Float, var base: Float,
        val initialAlpha: Float, var nativeAlpha: Float, var applied: Float = 0f,
        var appliedAlpha: Float? = null)
    private val entries = ArrayList<Entry>(2)
    private val xy = IntArray(2)

    fun begin(controller: Any, root: View) {
        restore()
        val wrapper = controller.field("mKeyguardStatusBase")
        val clock = (wrapper.field("mClockContainer") as? View)
            ?: (wrapper.field("mFaceWidgetContainer") as? View)
        val shortcuts = controller.field("mKeyguardSecBottomArea") as? View
        for (v in listOfNotNull(clock, shortcuts).distinct()) {
            if (!v.isAttachedToWindow || !v.isShown || v.rootView !== root.rootView) continue
            v.getLocationOnScreen(xy)
            entries.add(Entry(v, xy[1].toFloat(), v.translationY, v.alpha, v.alpha))
        }
    }

    fun move(distance: Float) {
        if (!distance.isFinite() || distance < 0f) return
        for (e in entries) {
            val v = e.view
            if (!v.isAttachedToWindow) continue
            if (abs(v.translationY - (e.base + e.applied)) > .5f) {
                e.base = v.translationY
                e.applied = 0f
            }
            v.getLocationOnScreen(xy)
            val unmodifiedY = xy[1] - e.applied
            val needed = KeyguardSwipeGeometry.correction(e.startY, unmodifiedY, distance)
            e.applied = needed
            val translation = e.base + needed
            if (v.translationY != translation) v.translationY = translation

            // Do not touch visibility, ancestor alpha, or any authentication UI.
            val last = e.appliedAlpha
            if (last == null || abs(v.alpha - last) > .005f) e.nativeAlpha = v.alpha
            val desired = maxOf(e.nativeAlpha, e.initialAlpha)
            if (v.alpha != desired) v.alpha = desired
            e.appliedAlpha = desired
        }
    }

    fun restore() {
        for (e in entries) {
            if (abs(e.view.translationY - (e.base + e.applied)) <= .5f)
                e.view.translationY = e.base
            val last = e.appliedAlpha
            if (last != null && abs(e.view.alpha - last) <= .005f)
                e.view.alpha = e.nativeAlpha
        }
        entries.clear()
    }
}
