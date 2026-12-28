package com.backbar.crystal.xposed.systemui

import android.view.View
import android.graphics.Rect
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.intercept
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
        var limit = zone(window, option)?.top?.minus(winY) ?: height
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

        private var auth = WeakReference<Any>(null)
        private val device by lazy { HookEnv.findClass("com.android.systemui.util.DeviceState") }

        // Observe controller creation only. Never intercept a credential,
        // authentication result, enrollment request or permission check.
        fun install(): Int {
            var count = 0
            for (name in listOf("com.android.systemui.biometrics.AuthController",
                    "com.android.keyguard.KeyguardUpdateMonitor")) {
                val type = HookEnv.findClass(name) ?: continue
                for (ctor in type.declaredConstructors) {
                    if (ctor.intercept { chain ->
                        val result = chain.proceed()
                        chain.thisObject?.let { owner ->
                            if (name.endsWith("AuthController")) auth = WeakReference(owner)
                            else monitor = WeakReference(owner)
                        }
                        result
                    } != null) count++
                }
            }
            return count
        }

        private fun zone(root: View, option: Boolean?): SensorZone? {
            if (root.display?.displayId != 0 || root.width >= root.height) return null
            val m = monitor.get()
            val listening = m.call("isFingerprintDetectionRunning") as? Boolean
            if (!SensorZone.reserve(option, listening)) return null
            val w = root.width
            val h = root.height
            val bounds = auth.get().field("mUdfpsBounds") as? Rect
            if (bounds != null) SensorZone.measured(w,h,bounds.left,bounds.top,bounds.right,bounds.bottom)
                ?.let { return it }
            if (m.call("isUdfpsSupported") == false) return null
            val distance = device.callStatic("getInDisplayFingerprintHeight") as? Int ?: return null
            val size = device.callStatic("getInDisplayFingerprintImageSize") as? Int ?: return null
            return SensorZone.samsung(w,h,distance,size)
        }

        fun protects(root: View, x: Float, y: Float): Boolean {
            val target = zone(root, keypadFingerprint()) ?: return false
            return target.covers(x,y,12f * root.resources.displayMetrics.density)
        }

        // Reuse the shade's existing monitor. No stored biometric state.
        fun observe(panel: Any?) {
            val current = panel.field("mUpdateMonitor") ?: panel.field("mKeyguardUpdateMonitor") ?: return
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
