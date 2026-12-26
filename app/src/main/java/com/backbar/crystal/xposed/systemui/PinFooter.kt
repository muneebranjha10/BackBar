package com.backbar.crystal.xposed.systemui

import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import com.backbar.crystal.xposed.hook.field
import kotlin.math.roundToInt

internal object PinFooterGeometry {
    // Centers match the 644 x 1395 opening preview. Keep the middle clear
    // for the optical sensor and respect the actual Samsung parent bounds.
    data class Pairing(val emergency: Int, val cancel: Int)
    fun place(width: Int, left: Int, right: Int, emergency: Int, cancel: Int,
              recovery: Boolean, rtl: Boolean): Pairing? {
        if (recovery || left < 0 || right > width || left >= right ||
            minOf(emergency, cancel) <= 0) return null
        val first = if (rtl) cancel else emergency
        val last = if (rtl) emergency else cancel
        val a = maxOf(left, (width * 118f / 644f).roundToInt() - first / 2)
        val b = minOf(right - last, (width * 537f / 644f).roundToInt() - last / 2)
        if (a + first > width * .42f || b < width * .58f) return null
        return if (rtl) Pairing(b, a) else Pairing(a, b)
    }

    fun drop(height: Int, center: Int, available: Int): Int =
        ((height * 1269f / 1395f).roundToInt() - center).coerceIn(0, maxOf(0, available))
}

/** Keep Samsung's emergency action and all recovery controls in their real
 * parent. Cancel is available only in the verified PIN window with native Back. */
internal class PinFooter(private val panel: ViewGroup) {
    private val point = IntArray(2)
    private var action: TextView? = null
    private var emergency: TextView? = null
    private var container: View? = null
    private var oldX = 0f
    private var oldY = 0f
    private var appliedX = 0f
    private var appliedY = 0f
    private var rejected = false
    private fun child(name: String): View? {
        val id = PinPanelFit.systemId(panel, name)
        return if (id > 0) panel.findViewById<View>(id) else null
    }
    private fun back(): OnBackInvokedCallback? {
        var p = panel.parent as? View
        while (p != null) {
            if (p.javaClass.name == "com.android.keyguard.KeyguardBouncerContainer")
                return p.field("mOnBackInvokedCallback") as? OnBackInvokedCallback
            p = p.parent as? View
        }
        return null
    }
    fun clear() {
        val button = action
        action = null
        emergency?.let { if (it.translationX == appliedX) it.translationX = oldX }
        container?.let { if (it.translationY == appliedY) it.translationY = oldY }
        emergency = null
        container = null
        if (button != null) {
            button.setOnClickListener(null)
            (button.parent as? ViewGroup)?.removeView(button)
        }
    }

    fun update() {
        if (rejected) return
        val window = panel.rootView
        val w = window.width
        val h = window.height
        if (w <= 0 || h <= w || panel.resources.configuration.fontScale > 1.15f) return clear()
        val native = emergency ?: child("emergency_call_button") as? TextView ?: return clear()
        val row = native.parent as? LinearLayout ?: return clear()
        val footer = row.parent as? ViewGroup ?: return clear()
        val wrapper = footer.parent as? ViewGroup ?: return clear()
        if (!native.isShown || native.width <= 0 || native.height <= 0 ||
            row.orientation != LinearLayout.HORIZONTAL || row.width < w * .76f ||
            footer.javaClass.name != "com.android.keyguard.SecEmergencyCarrierArea" ||
            native.javaClass.name != "com.android.keyguard.EmergencyButton" ||
            (action != null && action?.parent !== row)) return clear()
        for (i in 0 until row.childCount) {
            val item = row.getChildAt(i)
            if (item !== native && item !== action && item.visibility != View.GONE) return clear()
        }
        if (action == null && (back() == null || footer !== child("keyguard_selector_fade_container") ||
                row !== child("keyguard_emergency_button_area") ||
                child("emergency_call_button_flex")?.isShown == true)) return
        val density = panel.resources.displayMetrics.density
        val size = minOf(native.textSize, w * .043f)
        val button = action ?: TextView(panel.context).apply {
            text = context.getString(android.R.string.cancel)
            gravity = Gravity.CENTER
            setSingleLine()
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            typeface = Typeface.create(native.typeface, 600, false)
            setTextColor(native.textColors)
            isFocusable = true
            setOnClickListener {
                if (action === this && panel.isShown && panel.hasWindowFocus() &&
                    !DozeTracker.isDozing && isShown && row.isShown) {
                    runCatching { back()?.onBackInvoked() }
                }
            }
        }
        val cw = maxOf((density*48).roundToInt(),
            kotlin.math.ceil(button.paint.measureText(button.text.toString()) + 20*density).toInt())
        if (cw + native.width > row.width - row.paddingLeft - row.paddingRight ||
            button.paint.fontMetricsInt.let { it.bottom - it.top } > native.height) return clear()
        row.getLocationInWindow(point)
        val start = point[0]
        val gap = (density * 4).roundToInt()
        val plan = PinFooterGeometry.place(w, start + gap, start + row.width - gap,
            native.width, cw, false, row.layoutDirection == View.LAYOUT_DIRECTION_RTL) ?: return clear()
        if (action == null) {
            oldX = native.translationX
            oldY = footer.translationY
            emergency = native
            container = footer
            action = button
            row.addView(button, LinearLayout.LayoutParams(cw, native.height))
            return
        }
        if (button.width <= 0) return
        if (button.width != cw || button.height != native.height) {
            rejected = true
            return clear()
        }
        appliedX = (plan.emergency - start - native.left).toFloat()
        native.translationX = appliedX
        button.translationX = (plan.cancel - start - button.left).toFloat()
        if (button.currentTextColor != native.currentTextColor) button.setTextColor(native.textColors)
        wrapper.getLocationInWindow(point)
        val top = point[1] + footer.top
        val nav = window.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
        val bottom = minOf(h-nav, point[1]+wrapper.height)
        val center = top + row.top + native.top + native.height/2
        appliedY = PinFooterGeometry.drop(h, center, bottom - top - footer.height).toFloat()
        footer.translationY = appliedY
    }
}