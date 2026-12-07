package com.backbar.crystal.xposed.systemui

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import com.backbar.crystal.xposed.hook.call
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
    private val diagnostics = HashSet<String>()
    private val seen = WeakHashMap<View, Boolean>()
    private val retried = WeakHashMap<View, Boolean>()
    private var installed = false
    private var enabled: () -> Boolean = { false }
    private var remote: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == PrefKeys.ENABLED || key == PrefKeys.CRYSTAL_SWITCHES) refresh()
    }

    fun startStandalone() {
        remote = runCatching { HookEnv.module.getRemotePreferences(PrefKeys.GROUP) }.getOrNull()
        if (remote == null) {
            HookEnv.log("LiquidBarSwitch: remote preferences unavailable; native switches unchanged")
            return
        }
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
            HookEnv.findClass("androidx.appcompat.widget.SeslToggleSwitch"),
            HookEnv.findClass("android.widget.SeslSwitch"),
            HookEnv.findClass("com.samsung.android.widget.SemSwitch"),
            HookEnv.findClass("com.samsung.android.settings.widget.SecSwitch")
        ).distinct()
        HookEnv.log("LiquidBarSwitch: active=$active classes=" + types.joinToString { it.name })
        return types.sumOf { type ->
            type.hookAll("onDraw") { chain ->
                val view = chain.thisObject as? View ?: return@hookAll chain.proceed()
                val canvas = chain.args.firstOrNull() as? Canvas ?: return@hookAll chain.proceed()
                if (nested.get() == true || Looper.myLooper() != Looper.getMainLooper() ||
                    !view.isShown) return@hookAll chain.proceed()
                if (view !is Checkable || !supported(view)) return@hookAll chain.proceed()
                seen[view] = true
                if (!active) {
                    diagnostic(view, "disabled: preference or master off")
                    return@hookAll chain.proceed()
                }
                if (!canvas.isHardwareAccelerated || view.scrollX != 0 || view.scrollY != 0)
                    return@hookAll chain.proceed()
                val geometry = Guard.run("NativeCrystalSwitch.geometry", null) { geometry(view) }
                if (geometry == null) {
                    diagnostic(view, "waiting for compatible drawable bounds")
                    // Initial drawable bounds may be assigned by the stock draw itself.
                    val result = chain.proceed()
                    if (retried.put(view, true) == null) view.postInvalidateOnAnimation()
                    return@hookAll result
                }
                val drawn = Guard.run("NativeCrystalSwitch.render", false) { render(view, canvas, geometry) }
                if (!drawn) {
                    diagnostic(view, "renderer fallback to stock")
                    return@hookAll chain.proceed()
                }
                diagnostic(view, "crystal drawn")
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
            HookEnv.log("LiquidBarSwitch: preference refresh active=$active")
            seen.keys.toList().forEach { it.invalidate() }
            if (!active) { states.values.forEach { it.dispose() }; states.clear() }
        }
    }

    private data class Geometry(val left: Float, val top: Float, val width: Float, val height: Float,
        val stockLeft: Float, val stockTop: Float, val stockRight: Float, val stockBottom: Float)

    private fun diagnostic(view: View, reason: String) {
        val key = view.javaClass.name + ": " + reason
        if (diagnostics.add(key)) HookEnv.log("LiquidBarSwitch: $key")
    }

    private fun supported(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        var recognized = false
        while (type != null) {
            if (type.name in supportedNames) { recognized = true; break }
            type = type.superclass
        }
        if (!recognized) return false
        val name = view.javaClass.name
        return name in supportedNames || name.startsWith("com.android.settings.") ||
            name.startsWith("com.samsung.android.settings.") ||
            name.startsWith("androidx.appcompat.widget.Sesl") ||
            name.startsWith("com.samsung.android.widget.")
    }

    private fun geometry(view: View): Geometry? {
        if (view !is Checkable) return null
        val showText = view.field("mShowText") == true || view.call("getShowText") == true
        if (showText && listOf(view.call("getTextOn"), view.call("getTextOff"),
                view.field("mTextOn"), view.field("mTextOff"))
                .any { it is CharSequence && it.isNotBlank() }) return null
        val track = (view.field("mTrackDrawable") ?: view.call("getTrackDrawable")) as? Drawable
            ?: return null
        val thumb = (view.field("mThumbDrawable") ?: view.call("getThumbDrawable")) as? Drawable
            ?: return null
        fun number(name: String) = (view.field(name) as? Number)?.toInt()
        val fieldBounds = listOf(number("mSwitchLeft"), number("mSwitchTop"),
            number("mSwitchRight"), number("mSwitchBottom"))
        fun valid(rect: Rect): Boolean = !rect.isEmpty && rect.left >= 0 && rect.top >= 0 &&
            rect.right <= view.width && rect.bottom <= view.height
        val stock = if (fieldBounds.all { it != null }) Rect(
            fieldBounds[0]!!, fieldBounds[1]!!, fieldBounds[2]!!, fieldBounds[3]!!)
            else Rect()
        val drawableBounds = Rect(track.bounds)
        // Samsung may use a smaller track and assign its bounds only in onDraw.
        val available = if (valid(stock)) stock else drawableBounds.takeIf(::valid) ?: return null
        val mask = Rect(available)
        if (valid(drawableBounds)) mask.union(drawableBounds)
        if (valid(thumb.bounds)) mask.union(thumb.bounds)
        val density = view.resources.displayMetrics.density
        if (available.width() < 18f*density || available.height() < 8f*density) return null
        val width = minOf(available.width().toFloat(), ToggleSpec.TRACK_W*density,
            available.height()*ToggleSpec.TRACK_W/ToggleSpec.TRACK_H)
        val height = width * ToggleSpec.TRACK_H / ToggleSpec.TRACK_W
        val left = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            available.left.toFloat() else available.right-width
        val top = (available.top+available.bottom-height)/2f
        return Geometry(left, top, width, height, mask.left.toFloat(), mask.top.toFloat(),
            mask.right.toFloat(), mask.bottom.toFloat())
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
        "androidx.appcompat.widget.SeslToggleSwitch", "com.samsung.android.widget.SemSwitch",
        "com.samsung.android.settings.widget.SecSwitch")
}
