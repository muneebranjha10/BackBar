package com.backbar.crystal.xposed.systemui

import android.annotation.SuppressLint
import android.app.ActivityManager
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Rect
import android.graphics.Typeface
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Lay out the existing controls. No proxy keypad, new input surface or
 * changes to the hierarchy. Compute and validate all bounds before moving
 * anything. A subsequent Samsung layout may reset any subset of the views.
 */
internal class PinPanelFit {
    private class Slot(val view: View, val target: Rect) {
        val parent = view.parent
        val original = Rect(view.left, view.top, view.right, view.bottom)
        fun matches(r: Rect) = view.top == r.top && view.left == r.left &&
            view.bottom == r.bottom && view.right == r.right
        fun place(r: Rect) {
            if (!matches(r)) view.layout(r.left, r.top, r.right, r.bottom)
        }
    }

    private val slots = ArrayList<Slot>(28)
    private val digits = ArrayList<PinDigits>(10)
    private val captions = ArrayList<PinTypeStyle>(2)
    var previewTypeface = false
        private set
    private var owner: ViewGroup? = null
    private var messageSlot: Slot? = null
    private var messageStart = 0
    private var messageEnd = 0
    private var layout: PinLayoutSpec? = null
    private var applied = false
    var invalidLabels = false
        private set
    fun verifyLabels(): Boolean {
        if (!applied || digits.size != 10) return false
        for (label in digits) if (!label.readable() && !label.apply()) {
            invalidLabels = true
            return false
        }
        return true
    }
    private var baseWidth = 0
    private var baseHeight = 0
    var adjusted = false
        private set

    private fun slot(v: View, x: Int, y: Int, w: Int, h: Int) {
        slots.add(Slot(v, Rect(x, y, x + w, y + h)))
    }

    fun restore() {
        val panel = owner
        owner = null
        PinLockArtwork.clear()
        for (label in captions) runCatching { label.restore() }
        captions.clear()
        previewTypeface = false
        for (label in digits) runCatching { label.restore() }
        digits.clear()
        if (applied) {
            for (s in slots) runCatching {
                if (s.view.parent === s.parent && s.matches(s.target)) s.place(s.original)
            }
            // Re-run OEM measurement after restoring the original type metrics.
            panel?.requestLayout()
        }
        messageSlot = null
        layout = null
        applied = false
        adjusted = false
        slots.clear()
    }

    fun refresh(): Boolean {
        val panel = owner ?: return false
        val window = panel.rootView
        if (baseWidth != window.width || baseHeight != window.height ||
            slots.any { it.view.parent !== it.parent }) return false
        val msg = messageSlot ?: return false
        val size = msg.view.measuredHeight
        val top = layout?.messageTop(messageStart, messageEnd, size) ?: return false
        msg.target.top = top - messageStart
        msg.target.bottom = msg.target.top + size
        applied = true
        for (slot in slots) if (slot.view.visibility != View.GONE) slot.place(slot.target)
        for (d in digits) if (!d.apply()) {
            invalidLabels = true
            return false
        }
        for (label in captions) label.apply()
        PinLockArtwork.showPanel(panel)
        return true
    }

    fun fit(panel: ViewGroup, grid: LinearLayout, rows: List<LinearLayout>): Boolean {
        invalidLabels = false
        val window = panel.rootView
        val w = window.width
        val h = window.height
        fun id(name: String) = systemId(panel, name)
        fun child(name: String): View? = id(name).takeIf { it != 0 }?.let { panel.findViewById<View>(it) }
        if (w <= 0 || h <= w || panel.resources.configuration.fontScale > 1.35f ||
            grid.width < w * .5f || grid.height <= 0 || rows.size != 4 ||
            rows.indices.any { rows[it] !== grid.getChildAt(it) }) return false

        // Verify the exact phone hierarchy. Use resting coordinates, omitting
        // the OEM's transient translation during entry and dismissal.
        val wrapper = grid.parent as? LinearLayout ?: return false
        val frame = wrapper.parent as? FrameLayout ?: return false
        val input = frame.parent as? LinearLayout ?: return false
        val body = input.parent as? LinearLayout ?: return false
        val header = child("message_area") as? LinearLayout ?: return false
        val message = child("message_container") as? LinearLayout ?: return false
        val box = child("password_entry_box") as? ViewGroup ?: return false
        val banner = box.parent as? FrameLayout ?: return false
        val footer = child("keyguard_selector_fade_container") ?: return false
        val split = child("split_touch_bottom_container") ?: return false
        if (input !== child("input_container") || body !== child("bottom_container") ||
            header.parent !== body || message.parent !== banner || banner.parent !== header ||
            wrapper.getChildAt(0) !== grid || wrapper.childCount != 2 || footer.parent !== wrapper ||
            frame.childCount != 2 || split.parent !== frame || input.childCount != 1 ||
            child("emergency_call_button_flex")?.isShown == true ||
            minOf(frame.width, wrapper.width, input.width) < w * .76f ||
            box.height <= 0 || !box.isShown || footer.height <= 0) return false
        val origin = IntArray(2)
        fun position(v: View): Boolean {
            var current = v
            origin[0] = 0
            origin[1] = 0
            while (current !== window) {
                val parent = current.parent as? View ?: return false
                if (current.scaleX != 1f || current.scaleY != 1f || current.rotation != 0f ||
                    parent.scrollX != 0 || parent.scrollY != 0) return false
                origin[0] += current.left
                origin[1] += current.top
                current = parent
            }
            return true
        }
        if (!position(body)) return false
        val bodyY = origin[1]
        if (!position(wrapper)) return false
        val startX = origin[0]
        val oldY = origin[1]
        if (abs(startX + wrapper.width / 2 - w / 2) > w * .035f ||
            abs(startX + grid.left + grid.width / 2 - w / 2) > w * .055f) return false
        val inputBottom = bodyY + input.bottom
        if (inputBottom > h || oldY + footer.bottom > inputBottom + 1) return false
        val hardware = panel.context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        // Only query enrollment for the active user; an inaccessible or ambiguous
        // state keeps the old conservative sensor reservation. Never inspect credentials.
        val enrolled = if (hardware) enrolled(panel) else false
        val scanner = PinLegibility.reserveFingerprint(hardware, enrolled)
        val emergency = child("emergency_call_button")
        val originalFooter = oldY + footer.top
        val emergencyCenter = if (emergency != null && emergency.isShown && position(emergency))
            origin[1] + emergency.height / 2 else null
        val footerY = PinLegibility.footerTop(originalFooter, footer.height, inputBottom,
            emergencyCenter, h, scanner)
        var limit = PinLegibility.limit(Build.MODEL, scanner, h, footerY)
        // Do not place buttons over a visible sensor target in this window.
        for (name in arrayOf("udfps_touch_overlay", "udfps_lockscreen_fp", "keyguard_fingerprint_icon", "device_entry_icon_view")) {
            // The generic entry icon may be a lock/face icon, not a fingerprint.
            // Explicit, visible fingerprint targets always retain their exclusion.
            // A confirmed no-fingerprint state cannot have a usable fingerprint
            // target. Samsung may leave an old icon/overlay measured after removal.
            if (!scanner) continue
            val token = id(name)
            if (token == 0) continue
            val sensor = window.findViewById<View>(token) ?: continue
            if (!sensor.isShown || sensor.alpha <= 0f || sensor.height !in 1..(h/4)) continue
            val where = IntArray(2)
            window.getLocationOnScreen(where)
            val winY = where[1]
            sensor.getLocationOnScreen(where)
            if (where[1] - winY > h / 2) limit = minOf(limit, where[1] - winY)
        }
        val plan = PinLayoutSpec.create(w, h, panel.resources.displayMetrics.density, limit) ?: return false
        val d = plan.diameter
        val startY = plan.inputTop
        val area = inputBottom - startY
        if (startY < bodyY || startX > plan.left(0) || startX + wrapper.width < plan.left(2) + d ||
            area <= 0 || plan.bottom > limit) return false
        val promptTop = maxOf(bodyY, (h * .12f).toInt())
        val boxTop = plan.dotsY - box.height / 2
        val bannerHeight = boxTop + box.height - promptTop
        if (plan.messageTop(promptTop, boxTop, message.measuredHeight) == null ||
            boxTop + box.height > startY || bannerHeight <= 0) return false

        // Keep the real status/error/hint area and the original indicator
        // container. No inspection of any content inside either one.
        slot(header, header.left, promptTop - bodyY, header.width, bannerHeight)
        slot(banner, banner.left, 0, banner.width, bannerHeight)
        slot(message, message.left, 0, message.width, message.height)
        messageSlot = slots.last()
        messageStart = promptTop
        messageEnd = boxTop
        layout = plan
        slot(box, box.left, boxTop - promptTop, box.width, box.height)
        slot(input, input.left, startY - bodyY, input.width, area)
        slot(frame, frame.left, 0, frame.width, area)
        slot(split, split.left, 0, split.width, area)
        slot(wrapper, wrapper.left, 0, wrapper.width, area)
        // Preserve emergency and recovery actions as one unit with the
        // complete hit regions, using their native location when constrained.
        val targetFooter = if (scanner && emergencyCenter != null)
            originalFooter + plan.emergencyY - emergencyCenter else footerY
        val finalFooter = if (targetFooter >= originalFooter && targetFooter + footer.height <= inputBottom)
            targetFooter else footerY
        slot(footer, footer.left, finalFooter - startY, footer.width, footer.height)
        slot(grid, 0, plan.first - startY, wrapper.width, plan.bottom - plan.first)

        val font = PinTypography.load(panel.context)
        previewTypeface = font != null
        val face = font ?: Typeface.create("sans-serif", Typeface.NORMAL)
        // Keep all of Samsung's localized prompts. Never replace lockout
        // instructions with a mock string. Respect enlarged system text.
        if (panel.resources.configuration.fontScale <= 1.02f) {
            val title = child("sec_bouncer_message_area") as? TextView
            if (title != null && title.parent === message)
                captions.add(PinTypeStyle(title, face, plan.promptPixels, plan.promptPixels / 75f))
            if (emergency is TextView)
                captions.add(PinTypeStyle(emergency, face, plan.emergencyPixels))
        }
        val digitId = id("digit_text")
        val lettersId = id("klondike_text")
        val erase = child("delete_button") ?: return false
        val enter = child("key_enter")
        val enterLabel = child("key_enter_text")
        val last = rows.last()
        if (erase.parent !== last || enter?.isShown == true && enterLabel?.isShown == true) return false
        for ((i,row) in rows.withIndex()) {
            if (row.translationX != 0f || row.translationY != 0f || row.rotation != 0f ||
                row.scaleX != 1f || row.scaleY != 1f) return false
            slot(row, 0, plan.top(i) - plan.first, wrapper.width, d)
            val cells = List(row.childCount) { row.getChildAt(it) }
            val numbers = cells.filter { it.javaClass.name == "com.android.keyguard.SecNumPadKey" }
                .sortedBy { it.left }
            if (numbers.size != (if (i == 3) 1 else 3)) return false
            for ((j,key) in numbers.withIndex()) {
                val col = if (i == 3) 1 else j
                val label = PinDigits.find(key as? ViewGroup ?: return false, digitId,
                    lettersId, plan.fontPixels, face) ?: return false
                digits.add(label)
                slot(key, plan.left(col) - startX, 0, d, d)
            }
            for (cell in cells) {
                if (cell in numbers) continue
                if (i != 3 || cell !== erase && cell !== enter && cell !== enterLabel) return false
                // Move the real actions. Preserve both Samsung confirmation variants.
                slot(cell, plan.left(if (cell === erase) 2 else 0) - startX, 0, d, d)
            }
        }
        if (digits.size != 10) return false
        owner = panel
        baseWidth = w
        baseHeight = h
        adjusted = plan.adjusted
        return refresh()
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun enrolled(panel: ViewGroup): Boolean? = runCatching {
        val context = panel.context
        val monitor = PinKeyMotion.fingerprintMonitor(panel)
        val active = (runCatching { ActivityManager::class.java.callStatic("getCurrentUser") }.getOrNull() as? Int)
            ?: (runCatching { monitor?.call("getCurrentUser") }.getOrNull() as? Int)
            ?: return@runCatching null
        if (active < 0) return@runCatching null
        val monitorUser = runCatching { monitor?.call("getCurrentUser") }.getOrNull() as? Int
        val currentMonitor = monitor?.takeIf { monitorUser == null || monitorUser == active }
        // Samsung's explicit lock-screen fingerprint option is not the same as
        // temporary lockout or a stopped fingerprint listener.
        val option = runCatching { currentMonitor?.call("isFingerprintOptionEnabled") }.getOrNull() as? Boolean
        val possible = runCatching { currentMonitor?.call("isUnlockWithFingerprintPossible", active) }.getOrNull() as? Boolean
        val service = runCatching { context.getSystemService("fingerprint") }.getOrNull()
        // The explicit-user overload does not require the SystemUI context to
        // represent the foreground user. Service permission errors remain unknown.
        val direct = runCatching { service?.call("hasEnrolledFingerprints", active) }.getOrNull() as? Boolean
        val contextUser = runCatching { context.call("getUserId") }.getOrNull() as? Int
        val fallback = if (direct == null && contextUser == active)
            runCatching { service?.call("hasEnrolledFingerprints") }.getOrNull() as? Boolean else null
        PinLegibility.fingerprintForLayout(direct ?: fallback, option, possible)
    }.getOrNull()

    companion object {
        @SuppressLint("DiscouragedApi")
        fun systemId(panel: View, name: String): Int =
            runCatching { panel.resources.getIdentifier(name, "id", "com.android.systemui") }
                .getOrDefault(0)
    }
}
