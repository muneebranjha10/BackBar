package com.backbar.crystal.xposed.systemui

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Checkable
import android.widget.Switch
import androidx.core.graphics.ColorUtils
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import java.util.WeakHashMap

/** Presentation only. Native click, checked state, text, haptics and accessibility stay native. */
object NativeCrystalSwitch {
    private val states = WeakHashMap<View, ViewSwitchMotion>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val main = Handler(Looper.getMainLooper())
    private val nested = ThreadLocal<Boolean>()
    private var active = false
    private var installed = false
    private var enabled: () -> Boolean = { false }
    private var remote: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == PrefKeys.ENABLED || key == PrefKeys.CRYSTAL_SWITCHES) refresh()
    }

    fun startStandalone() {
        remote = runCatching { HookEnv.module.getRemotePreferences(PrefKeys.GROUP) }.getOrNull()
        if (remote == null) return
        remote?.registerOnSharedPreferenceChangeListener(listener)
        HookEnv.log("NativeCrystalSwitch: " + install {
            runCatching {
                remote?.getBoolean(PrefKeys.ENABLED, false) == true &&
                    remote?.getBoolean(PrefKeys.CRYSTAL_SWITCHES, false) == true
            }.getOrDefault(false)
        } + " native hooks")
    }

    fun install(isEnabled: () -> Boolean): Int {
        if (installed) return 0
        installed = true
        enabled = isEnabled
        active = runCatching(enabled).getOrDefault(false)
        val types = listOfNotNull(
            Switch::class.java,
            HookEnv.findClass("androidx.appcompat.widget.SwitchCompat"),
            HookEnv.findClass("androidx.appcompat.widget.SeslSwitchCompat"),
            HookEnv.findClass("android.widget.SeslSwitch")
        ).distinct()
        return types.sumOf { type ->
            type.hookAll("onDraw") { chain ->
                val view = chain.thisObject as? View ?: return@hookAll chain.proceed()
                val canvas = chain.args.firstOrNull() as? Canvas ?: return@hookAll chain.proceed()
                if (!active || nested.get() == true || !canvas.isHardwareAccelerated ||
                    Looper.myLooper() != Looper.getMainLooper() || !view.isShown ||
                    view.scrollX != 0 || view.scrollY != 0) return@hookAll chain.proceed()
                // Do not override custom material controls or subclasses with unrelated drawing.
                if (view.javaClass.name !in supportedNames && !view.javaClass.name.startsWith("com.android.settings.widget."))
                    return@hookAll chain.proceed()
                val geometry = Guard.run("NativeCrystalSwitch.geometry", null) { geometry(view) }
                    ?: return@hookAll chain.proceed()
                val drawn = Guard.run("NativeCrystalSwitch.render", false) { render(view, canvas, geometry) }
                if (!drawn) return@hookAll chain.proceed()
                // Keep the native draw call for labels, layout state and other content, but
                // clip out only the original track/thumb. No mutation of stock drawable alpha.
                val save = canvas.save()
                nested.set(true)
                try {
                    canvas.clipOutRect(geometry.stockLeft, geometry.stockTop, geometry.stockRight, geometry.stockBottom)
                    chain.proceed()
                } finally {
                    nested.remove()
                    canvas.restoreToCount(save)
                }
            }
        }
    }

    fun refresh() {
        main.post {
            active = runCatching(enabled).getOrDefault(false)
            states.keys.toList().forEach { it.invalidate() }
        }
    }

    private data class Geometry(val left: Float, val top: Float, val width: Float, val height: Float,
        val stockLeft: Float, val stockTop: Float, val stockRight: Float, val stockBottom: Float)

    private fun geometry(view: View): Geometry? {
        if (view !is Checkable || view.field("mShowText") == true) return null
        if (view.field("mTrackDrawable") == null || view.field("mThumbDrawable") == null) return null
        fun number(name: String) = (view.field(name) as? Number)?.toFloat()
        val l = number("mSwitchLeft") ?: return null
        val t = number("mSwitchTop") ?: return null
        val r = number("mSwitchRight") ?: return null
        val b = number("mSwitchBottom") ?: return null
        val density = view.resources.displayMetrics.density
        if (!l.isFinite() || !t.isFinite() || !r.isFinite() || !b.isFinite() ||
            l < 0f || t < 0f || r > view.width || b > view.height ||
            r-l < 32f*density || b-t < 16f*density) return null
        val width = minOf(r-l, 64f*density)
        val height = minOf(b-t, 28f*density, width * 28f/64f)
        val left = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) l else r-width
        val top = (t+b-height)/2f
        return Geometry(left, top, width, height, l, t, r, b)
    }

    private fun render(view: View, canvas: Canvas, g: Geometry): Boolean {
        val density = view.resources.displayMetrics.density
        val checked = (view as Checkable).isChecked
        val fraction = ((view.field("mThumbPosition") as? Number)?.toFloat()
            ?: if (checked) 1f else 0f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: return false
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val motion = states.getOrPut(view) { ViewSwitchMotion() }
        motion.update(fraction, view.isEnabled && (view.isPressed || (view.field("mTouchMode") as? Number)?.toInt() == 2),
            SystemClock.uptimeMillis())
        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val resolved = SurfaceBehind.color(view)
        val base = if (Color.alpha(resolved) > 0) ColorUtils.setAlphaComponent(resolved, 255)
            else if (night) Color.BLACK else Color.WHITE
        val off = if (night) 0x5C787880 else 0x33787878
        val on = if (night) 0xFF8397B8.toInt() else 0xFF34C759.toInt()
        val track = ColorUtils.blendARGB(off, on, fraction)
        val opacity = if (view.isEnabled) 1f else .38f
        paint.color = track
        paint.alpha = (Color.alpha(track)*opacity).toInt()
        val radius = g.height / 2f
        canvas.drawRoundRect(g.left, g.top, g.left+g.width, g.top+g.height, radius, radius, paint)
        motion.thumb.drawToggle(canvas, g.left, g.top, g.width, g.height,
            if (rtl) 1f-fraction else fraction,
            if (view.isEnabled) motion.press else 0f, motion.velocity, density,
            ColorUtils.compositeColors(track, base), base, opacity,
            0f, view.width.toFloat(), 0f, view.height.toFloat())
        if (motion.animating && view.isEnabled) view.postInvalidateOnAnimation()
        return true
    }

    private val supportedNames = setOf("android.widget.Switch", "android.widget.SeslSwitch",
        "androidx.appcompat.widget.SwitchCompat", "androidx.appcompat.widget.SeslSwitchCompat",
        "com.samsung.android.widget.SemSwitch")
}
