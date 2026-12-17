package com.backbar.crystal.xposed.systemui

import android.view.View
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import java.lang.ref.WeakReference

/** Measure only the lower-screen icon/target, never the full sensor window.
 * Resolve the vendor names once per owner, outside the scrolling path. */
internal class LockClearance(owner: View) {
    private val targets = arrayOf("udfps_touch_overlay", "udfps_lockscreen_fp",
        "keyguard_fingerprint_icon", "device_entry_icon_view").map {
        PinPanelFit.systemId(owner, it)
    }.filter { it != 0 }.toIntArray()
    private val position = IntArray(2)

    fun sensorTop(window: View, option: Boolean?): Int? {
        val height = window.height
        window.getLocationOnScreen(position)
        val winY = position[1]
        var limit = height
        for (id in targets) {
            val sensor = window.findViewById<View>(id) ?: continue
            if (!sensor.isShown || sensor.alpha <= 0f || sensor.height !in 1..(height / 4)) continue
            // An idle lock glyph can reuse the entry view without fingerprint unlock.
            if (option == false && !sensor.isClickable && !sensor.isFocusable) continue
            sensor.getLocationOnScreen(position)
            val top = position[1] - winY
            if (top > height / 2 && PinLegibility.lowerIcon(top + sensor.height / 2, sensor.height, height))
                limit = minOf(limit, top)
        }
        return limit.takeIf { it < height }
    }

    companion object {
        private var monitor = WeakReference<Any>(null)

        // Reuse the shade's existing reference. Query the current user's
        // layout option at fit time, never enrollments or biometric data.
        fun observe(panel: Any?) {
            val current = panel.field("mUpdateMonitor") ?: return
            if (monitor.get() !== current) monitor = WeakReference(current)
        }

        fun fingerprintOption(): Boolean? = runCatching {
            monitor.get()?.call("isFingerprintOptionEnabled") as? Boolean
        }.getOrNull()
    }
}
