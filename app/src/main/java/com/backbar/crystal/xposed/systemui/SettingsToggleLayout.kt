package com.backbar.crystal.xposed.systemui

import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.TextView
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Reserve the original 64x28dp track plus room for the 1.5x elastic thumb.
 * Samsung's native drawables keep their original dimensions: they are masked
 * separately. Only label-free Settings widgets and a fixed-size widget_frame
 * are resized. No changes to rows, labels, click listeners or checked state.
 */
internal object SettingsToggleLayout {
    private const val TAG = "LiquidBarSwitch"
    private const val SIDE_ROOM_DP = 12f
    private const val MIN_HEIGHT_DP = 48f
    private val pending = WeakHashMap<View, Boolean>()
    private val original = WeakHashMap<View, Reservation>()
    private val frames = WeakHashMap<ViewGroup, FrameReservation>()

    private class FrameReservation(val width: Int, val minimum: Int) {
        var refs = 0
    }
    private data class Reservation(
        val width: Int, val height: Int, val minWidth: Int, val minHeight: Int,
        val frame: ViewGroup?, val listener: View.OnAttachStateChangeListener
    )

    fun isLabelFree(view: View): Boolean =
        view is TextView && view is Checkable && view.text.isNullOrEmpty()

    fun request(view: View) {
        if (!isLabelFree(view) || !view.isAttachedToWindow ||
            original.containsKey(view) || pending.put(view, true) != null) return
        view.post {
            pending.remove(view)
            if (!NativeCrystalSwitch.directSettingsEnabled() || !view.isAttachedToWindow ||
                !isLabelFree(view) || original.containsKey(view)) return@post
            runCatching { reserve(view) }.onFailure {
                Log.w(TAG, "Switch layout reservation failed", it)
                restore(view)
            }
        }
    }

    private fun reserve(view: View) {
        val lp = view.layoutParams ?: return
        val density = view.resources.displayMetrics.density
        val trackWidth = ceil(ToggleSpec.TRACK_W*density).toInt()
        val trackHeight = ceil(ToggleSpec.TRACK_H*density).toInt()
        val desiredWidth = ceil((ToggleSpec.TRACK_W+2*SIDE_ROOM_DP)*density).toInt()
        val desiredHeight = ceil(MIN_HEIGHT_DP*density).toInt()
        // Keep MATCH_PARENT dimensions and existing larger hit targets.
        val width = if (lp.width == ViewGroup.LayoutParams.MATCH_PARENT) lp.width
            else maxOf(lp.width, desiredWidth, view.minimumWidth)
        val height = if (lp.height == ViewGroup.LayoutParams.MATCH_PARENT) lp.height
            else maxOf(lp.height, desiredHeight, view.minimumHeight)
        val parent = view.parent as? ViewGroup
        val frame = parent?.takeIf { p ->
            val name = runCatching { p.resources.getResourceEntryName(p.id) }.getOrDefault("")
            // Standard preference accessory container. Never alter the whole row.
            name == "widget_frame" || name == "switch_widget_frame" || name == "switch_frame" ||
                name == "switch_widget_container"
        }
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { restore(v) }
        }
        original[view] = Reservation(lp.width,lp.height,view.minimumWidth,view.minimumHeight,frame,listener)
        view.addOnAttachStateChangeListener(listener)
        if (frame != null) {
            val flp = frame.layoutParams
            if (flp != null) {
                val old = frames.getOrPut(frame) { FrameReservation(flp.width,frame.minimumWidth) }
                old.refs++
                val margins = (lp as? ViewGroup.MarginLayoutParams)?.let { it.leftMargin+it.rightMargin } ?: 0
                val required = desiredWidth + margins + frame.paddingLeft + frame.paddingRight
                frame.minimumWidth = maxOf(frame.minimumWidth, required)
                if (flp.width >= 0 && flp.width < required) {
                    flp.width = required
                    frame.layoutParams = flp
                }
            }
        }
        // WRAP_CONTENT must be made explicit: Samsung SwitchCompat.onMeasure may
        // ignore View.minimumWidth. Do not depend on its stock intrinsic width.
        view.minimumWidth = maxOf(view.minimumWidth,desiredWidth)
        view.minimumHeight = maxOf(view.minimumHeight,desiredHeight)
        lp.width = width
        lp.height = height
        view.layoutParams = lp
        view.requestLayout()
        view.invalidate()
        Log.i(TAG,"Reserved ${(desiredWidth/density).roundToInt()}x${(desiredHeight/density).roundToInt()}dp switch area; track=${trackWidth}x${trackHeight}px")
    }

    private fun restore(view: View) {
        pending.remove(view)
        val old = original.remove(view) ?: return
        view.removeOnAttachStateChangeListener(old.listener)
        view.minimumWidth=old.minWidth
        view.minimumHeight=old.minHeight
        view.layoutParams?.let {
            it.width=old.width
            it.height=old.height
            view.layoutParams=it
        }
        old.frame?.let { frame ->
            frames[frame]?.let { saved ->
                if (--saved.refs <= 0) {
                    frames.remove(frame)
                    frame.minimumWidth=saved.minimum
                    frame.layoutParams?.let { it.width=saved.width; frame.layoutParams=it }
                }
            }
        }
        view.requestLayout()
        view.invalidate()
    }

    fun clear() {
        original.keys.toList().forEach { restore(it) }
        pending.clear()
    }
}
