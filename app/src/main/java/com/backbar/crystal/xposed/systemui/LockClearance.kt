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

        // Reuse the shade's existing monitor. No stored biometric state.
        fun observe(panel: Any?) {
            val current = panel.field("mUpdateMonitor") ?: return
            if (monitor.get() !== current) monitor = WeakReference(current)
        }

        // Only at keypad fit time. One UI can retain the option after the
        // last print was removed. Use the under-display status only on an
        // under-display device. The measured target always has priority.
        fun keypadFingerprint(): Boolean? {
            val option = fingerprintOption()
            val m = monitor.get() ?: return option
            if (option == false) return false
            return runCatching {
                if (m.call("isUdfpsSupported") != true) option
                else PinLegibility.fingerprintActive(option, m.call("isUdfpsEnrolled") as? Boolean)
            }.getOrDefault(option)
        }

        fun fingerprintOption(): Boolean? = runCatching {
            monitor.get()?.call("isFingerprintOptionEnabled") as? Boolean
        }.getOrNull()
    }
}
