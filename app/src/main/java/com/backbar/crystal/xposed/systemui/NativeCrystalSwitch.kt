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
import android.animation.ValueAnimator
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import com.backbar.crystal.ui.theme.DarkPalette
import com.backbar.crystal.ui.theme.LightPalette
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import java.util.WeakHashMap

/** Presentation only. Native click, checked state, text, haptics and accessibility stay native. */
object NativeCrystalSwitch {
    private val states = WeakHashMap<View, NativeToggleMotion>()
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
            if (!active) { states.values.forEach { it.dispose() }; states.clear() }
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
        val width = minOf(r-l, ToggleSpec.TRACK_W*density, (b-t)*ToggleSpec.TRACK_W/ToggleSpec.TRACK_H)
        val height = width * ToggleSpec.TRACK_H / ToggleSpec.TRACK_W
        val left = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) l else r-width
        val top = (t+b-height)/2f
        return Geometry(left, top, width, height, l, t, r, b)
    }

    private fun render(view: View, canvas: Canvas, g: Geometry): Boolean {
        val checked = (view as Checkable).isChecked
        val raw = ((view.field("mThumbPosition") as? Number)?.toFloat()
            ?: if (checked) 1f else 0f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: return false
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val dragging = view.isEnabled && (view.field("mTouchMode") as? Number)?.toInt() == 2
        val held = view.isEnabled && (view.isPressed || dragging)
        val animate = view.isEnabled && ValueAnimator.areAnimatorsEnabled()
        val now = SystemClock.uptimeMillis()
        val motion = states[view] ?: NativeToggleMotion(checked).also { state ->
            states[view] = state
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    states.remove(v)?.dispose()
                    v.removeOnAttachStateChangeListener(this)
                }
            })
        }
        motion.update(checked, held, dragging, raw, now, animate)
        val animation = motion.animation
        val fraction = if (animate) animation.value.coerceIn(0f,1f) else if (checked) 1f else 0f
        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val resolved = SurfaceBehind.color(view)
        val base = if (Color.alpha(resolved) > 0) ColorUtils.setAlphaComponent(resolved, 255)
            else if (night) Color.BLACK else Color.WHITE
        val palette = if (night) DarkPalette else LightPalette
        val track = lerp(palette.toggleTrack, palette.toggleOn, fraction).toArgb()
        val opacity = if (view.isEnabled) 1f else .38f
        paint.color = track
        paint.alpha = (Color.alpha(track)*opacity).toInt()
        val radius = g.height / 2f
        canvas.drawRoundRect(g.left, g.top, g.left+g.width, g.top+g.height, radius, radius, paint)
        motion.optics.draw(canvas,g.left,g.top,g.width,g.height,fraction,
            if (animate) animation.pressProgress else 0f,
            if (animate) animation.scaleX else 1f, if (animate) animation.scaleY else 1f,
            if (animate) animation.velocity else 0f, track, base, opacity, rtl,
            view.width.toFloat(),view.height.toFloat())
        if (animate && motion.moving(now)) view.postInvalidateOnAnimation()
        return true
    }

    private val supportedNames = setOf("android.widget.Switch", "android.widget.SeslSwitch",
        "androidx.appcompat.widget.SwitchCompat", "androidx.appcompat.widget.SeslSwitchCompat",
        "com.samsung.android.widget.SemSwitch")
}
