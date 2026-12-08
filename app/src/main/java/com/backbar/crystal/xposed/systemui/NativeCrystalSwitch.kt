package com.backbar.crystal.xposed.systemui

import android.content.SharedPreferences
import android.app.Activity
import android.view.ViewGroup
import android.view.ViewTreeObserver
import java.lang.ref.WeakReference
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderNode
import android.text.Layout
import android.graphics.drawable.Drawable
import com.backbar.crystal.xposed.hook.call
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.prefs.ModulePrefs
import android.widget.Checkable
import android.widget.Switch
import android.widget.TextView
import android.animation.ValueAnimator
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import com.backbar.crystal.ui.theme.DarkPalette
import com.backbar.crystal.ui.theme.LightPalette
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.findField
import com.backbar.crystal.xposed.hook.intercept
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Presentation only. Native click, checked state, text, haptics and accessibility stay native. */
object NativeCrystalSwitch {
    private val states = WeakHashMap<View, NativeToggleMotion>()
    private val recordings = WeakHashMap<View, RenderNode>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val main = Handler(Looper.getMainLooper())
    private val nested = ThreadLocal<Boolean>()
    private var active = false
    private var green = false
    private var singleTap = true
    private var glassTint = 0f
    private val tapDowns = WeakHashMap<View, TapDown>()
    // Explicit native gesture lifecycle, independent of OEM delayed pressed flags.
    private val visualTouches = WeakHashMap<View, Boolean>()
    private val touchNested = ThreadLocal<Boolean>()
    private data class TapDown(val x: Float, val y: Float, val pointer: Int, var moved: Boolean = false)
    private val diagnostics = HashSet<String>()
    private val seen = WeakHashMap<View, Boolean>()
    private val roots = WeakHashMap<View, Boolean>()
    private val bound = WeakHashMap<View, Boolean>()
    private val bindMethods = HashSet<Method>()
    private val retried = WeakHashMap<View, Boolean>()
    private var installed = false
    private var discover = false
    private var originalCompose = false
    private var deviceCareHost = false
    private var systemUiDetails = false
    private val rendered = WeakHashMap<View, Boolean>()
    private val hookedDraws = HashSet<Method>()
    private val discoveredTypes = HashSet<Class<*>>()
    private val hookedTouches = HashSet<Method>()
    private var enabled: () -> Boolean = { false }
    private var remote: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == PrefKeys.ENABLED || key == PrefKeys.CRYSTAL_SWITCHES ||
            key == PrefKeys.SWITCH_COLOR_GREEN || key == PrefKeys.SWITCH_SINGLE_TAP || key == PrefKeys.GLOBAL_GLASS_TINT) refresh()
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

    fun install(discoverSettingsViews: Boolean = false, useOriginalCompose: Boolean = discoverSettingsViews,
        deviceCare: Boolean = false, quickPanelDetails: Boolean = false, isEnabled: () -> Boolean): Int {
        if (installed) return 0
        installed = true
        discover = discoverSettingsViews
        originalCompose = discoverSettingsViews && useOriginalCompose
        deviceCareHost = deviceCare
        systemUiDetails = quickPanelDetails
        enabled = isEnabled
        active = runCatching(enabled).getOrDefault(false)
        readSwitchOptions()
        val types = listOfNotNull(
            Switch::class.java,
            HookEnv.findClass("com.android.settings.widget.ToggleSwitch"),
            HookEnv.findClass("androidx.appcompat.widget.SwitchCompat"),
            if (systemUiDetails) HookEnv.findClass("com.android.systemui.qs.SecQSSwitch") else null,
            HookEnv.findClass("androidx.appcompat.widget.SeslSwitchCompat"),
            HookEnv.findClass("androidx.appcompat.widget.SeslToggleSwitch"),
            HookEnv.findClass("android.widget.SeslSwitch"),
            HookEnv.findClass("com.samsung.android.widget.SemSwitch"),
            HookEnv.findClass("com.samsung.android.settings.widget.SecSwitch"),
            HookEnv.findClass("com.google.android.material.materialswitch.MaterialSwitch"),
            HookEnv.findClass("com.google.android.material.switchmaterial.SwitchMaterial")
        ).distinct()
        report("active=$active classes=" + types.joinToString { it.name })
        var count = types.sumOf { hookDraw(it) }
        if (systemUiDetails) {
            // Verified legacy SystemUI detail header and nested Bluetooth preference.
            count += HookEnv.findClass("com.android.systemui.qs.SecQSDetailController")
                .hookAllAfter("setupDetailHeader") { chain, _ ->
                    (chain.thisObject.field("qsDetailHeaderSwitch") as? View)?.let(::onPreferenceWidget)
                }
            count += HookEnv.findClass("com.android.systemui.qs.SecQSSwitchPreference")
                .hookAllAfter("inflateSwitch") { _, result ->
                    (result as? View)?.let { scanRow(it, 80) }
                }
        }
        if (discover) {
            count += installRowDiscovery()
            // Verified Device Care DEX: both preference classes bind through Q(View).
            // Settings/launcher use syncSwitchView$1 or syncSwitchView instead.
            val bindNames = if (deviceCareHost) setOf("Q", "syncSwitchView", "syncSwitchView\$1")
                else setOf("syncSwitchView", "syncSwitchView\$1")
            for (name in listOf("androidx.preference.SwitchPreferenceCompat",
                    "androidx.preference.SwitchPreference")) {
                val preference = HookEnv.findClass(name) ?: continue
                for (method in preference.declaredMethods) {
                    if (method.name !in bindNames ||
                        !method.parameterTypes.contentEquals(arrayOf(View::class.java)) ||
                        method.returnType != Void.TYPE) continue
                    if (method.intercept { chain ->
                        val result = chain.proceed()
                        (chain.args.firstOrNull() as? View)?.let(::onPreferenceWidget)
                        result
                    } != null) {
                        count++
                        report("Bound switch via " + preference.name + "." + method.name + "(View)")
                    }
                }
            }
            if (deviceCareHost) {
                // DeviceCare.zip: DcSwitchView contains a real SwitchCompat in field u.
                // Handle the actual child, not the wrapping LinearLayout.
                val dc = HookEnv.findClass("com.samsung.android.sm.common.view.DcSwitchView")
                dc?.declaredConstructors?.forEach { ctor ->
                    if (ctor.intercept { chain ->
                        val result = chain.proceed()
                        val container = chain.thisObject
                        main.post {
                            (container.field("u") as? View)?.let(::onPreferenceWidget)
                        }
                        result
                    } != null) count++
                }
                count += dc.hookAllAfter("setSwitchChecked") { chain, _ ->
                    (chain.thisObject.field("u") as? View)?.let(::onPreferenceWidget)
                }
            }
            count += View::class.java.hookAllAfter("onAttachedToWindow") { chain, _ ->
                val view = chain.thisObject as? View ?: return@hookAllAfter
                if (view !is Checkable || Looper.myLooper() != Looper.getMainLooper()) return@hookAllAfter
                if (!view.javaClass.simpleName.contains("Switch", ignoreCase = true) && !supported(view)) return@hookAllAfter
                if (discoveredTypes.add(view.javaClass)) {
                    report("Attached widget ${view.javaClass.name}; supported=${supported(view)}")
                    if (supported(view)) hookDraw(view.javaClass)
                }
                if (active && supported(view)) SettingsToggleLayout.request(view)
            }
        }
        return count
    }

    private fun onPreferenceWidget(view: View) {
        if (Looper.myLooper() != Looper.getMainLooper() || view !is Checkable || !supported(view)) return
        seen[view] = true
        if (discoveredTypes.add(view.javaClass)) {
            hookDraw(view.javaClass)
            report("Preference bound " + view.javaClass.name)
        }
        if (active) {
            SettingsToggleLayout.request(view)
            view.invalidate()
        }
    }

    /** Settings DEX: ordinary, split, primary and main-switch preferences.
     * Device Care DEX: s(e0) and e0.a inherited from RecyclerView t1.
     * Scan actual bound row views; never treat arbitrary checkboxes as switches.
     */
    private fun installRowDiscovery(): Int {
        var count = 0
        val names = listOf(
            "androidx.preference.PreferenceGroupAdapter", "androidx.preference.SwitchPreferenceCompat",
            "androidx.preference.SwitchPreference", "androidx.preference.SecSwitchPreference",
            "androidx.preference.SeslSwitchPreferenceScreen", "androidx.preference.SecSwitchPreferenceScreen",
            "com.android.settingslib.PrimarySwitchPreference", "com.android.settingslib.RestrictedSwitchPreference",
            "com.android.settings.widget.SettingsMainSwitchPreference",
            "com.samsung.android.settings.widget.SecRestrictedSwitchPreference",
            "com.samsung.android.settings.widget.SecRestrictedSwitchPreferenceScreen",
            "com.samsung.android.sm.common.view.DcSwitchPreference"
        )
        for (name in names) {
            val type = HookEnv.findClass(name) ?: continue
            for (method in type.declaredMethods) {
                val params = method.parameterTypes
                if (method.returnType != Void.TYPE || params.isEmpty()) continue
                val holder = params[0].name
                val standard = method.name == "onBindViewHolder" &&
                    (holder == "androidx.preference.PreferenceViewHolder" ||
                        holder == "androidx.recyclerview.widget.RecyclerView\$ViewHolder")
                val obfuscated = deviceCareHost && method.name == "s" &&
                    holder == "androidx.preference.e0" && params.size == 1
                if ((!standard && !obfuscated) || !bindMethods.add(method)) continue
                if (method.intercept { chain ->
                    val result = chain.proceed()
                    val arg = chain.args.firstOrNull()
                    val row = (arg.field("itemView") ?: arg.field("a")) as? View
                    if (row != null) runCatching { scanRow(row, 180) }
                    result
                } != null) count++ else bindMethods.remove(method)
            }
        }
        // A bounded scan of visible activity trees also covers custom rows,
        // app pickers, dialogs within the Activity and unanticipated bind paths.
        count += Activity::class.java.hookAllAfter("onPostResume") { chain, _ ->
            val activity = chain.thisObject as? Activity ?: return@hookAllAfter
            val root = activity.window?.decorView ?: return@hookAllAfter
            root.post { runCatching { watchRoot(root) } }
        }
        if (deviceCareHost) {
            count += HookEnv.findClass("com.samsung.android.sm.battery.ui.BatteryActivity")
                .hookAllAfter("onResume") { chain, _ ->
                    val root = (chain.thisObject as? Activity)?.window?.decorView ?: return@hookAllAfter
                    root.post { runCatching { watchRoot(root) } }
                }
        }
        return count
    }

    private fun scanRow(root: View, limit: Int) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        var budget = limit
        fun visit(view: View) {
            if (--budget < 0 || view.visibility != View.VISIBLE) return
            if (view is Checkable && supported(view)) {
                if (bound.put(view,true) == null || !rendered.containsKey(view)) {
                    retried.remove(view)
                    onPreferenceWidget(view)
                }
                return
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                if (budget <= 0) break
                visit(view.getChildAt(i))
            }
        }
        visit(root)
    }

    private fun watchRoot(root: View) {
        if (!root.isAttachedToWindow || roots.put(root,true) != null) return
        val ref = WeakReference(root)
        var last = 0L
        val observer = root.viewTreeObserver
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val view = ref.get() ?: return@OnGlobalLayoutListener
            val now = SystemClock.uptimeMillis()
            if (active && now-last >= 100L) {
                last=now
                runCatching { scanRow(view,1600) }
            }
        }
        observer.addOnGlobalLayoutListener(listener)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                if (observer.isAlive) observer.removeOnGlobalLayoutListener(listener)
                else if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnGlobalLayoutListener(listener)
                roots.remove(v)
                v.removeOnAttachStateChangeListener(this)
            }
        })
        scanRow(root,1600)
        if (deviceCareHost) report("Device Care activity root scanned; active=$active")
    }

    private fun hookDraw(type: Class<*>): Int {
        // Settings' actual SwitchCompat.draw establishes track/thumb bounds and then
        // invokes super.draw, which dispatches onDraw. Hook the outer verified path
        // rather than depending on ART dispatching the inner onDraw hook.
        val canvasMethod: (Method) -> Boolean = { it.parameterTypes.contentEquals(arrayOf(Canvas::class.java)) }
        val outer = if (discover || systemUiDetails) type.findMethod("draw", canvasMethod)
            ?.takeIf { isSwitchClass(it.declaringClass) } else null
        hookTouch(type)
        val inner = type.findMethod("onDraw", canvasMethod)
            ?.takeIf { isSwitchClass(it.declaringClass) }
        // If a vendor overrides draw/onDraw without calling the expected
        // method, catch the real implementation. Nested guard prevents double paint.
        return listOfNotNull(outer,inner).distinct().sumOf(::hookCanvas)
    }

    private fun hookCanvas(method: Method): Int {
        if (!hookedDraws.add(method)) return 0
        val handle = method.intercept { chain ->
                val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                if (nested.get() == true || Looper.myLooper() != Looper.getMainLooper() ||
                    !view.isShown) return@intercept chain.proceed()
                if (view !is Checkable || !supported(view)) return@intercept chain.proceed()
                seen[view] = true
                if (!active) {
                    rendered.remove(view)
                    diagnostic(view, "disabled: preference or master off")
                    return@intercept chain.proceed()
                }
                if (!canvas.isHardwareAccelerated || view.scrollX != 0 || view.scrollY != 0) {
                    rendered.remove(view)
                    diagnostic(view, "unsupported canvas or scroll offset")
                    return@intercept chain.proceed()
                }
                if (reserveFullSize(view)) SettingsToggleLayout.request(view)
                val geometry = Guard.run("NativeCrystalSwitch.geometry", null) { geometry(view) }
                if (geometry == null) {
                    rendered.remove(view)
                    if (originalCompose) view.post { runCatching { SettingsComposeToggle.remove(view) } }
                    diagnostic(view, "waiting for compatible drawable bounds")
                    // Initial drawable bounds may be assigned by the stock draw itself.
                    val result = chain.proceed()
                    if (retried.put(view, true) == null) view.postInvalidateOnAnimation()
                    return@intercept result
                }
                // Direct reuse of LiquidToggle in the Settings process. Only mask stock
                // after the actual Compose component has completed a draw.
                if (originalCompose && runCatching { SettingsComposeToggle.update(view, geometry.left, geometry.top,
                        geometry.width, geometry.height) }.getOrDefault(false)) {
                    val save = canvas.save()
                    nested.set(true)
                    val result = try {
                        canvas.clipOutRect(geometry.stockLeft, geometry.stockTop, geometry.stockRight, geometry.stockBottom)
                        chain.proceed()
                    } finally {
                        nested.remove()
                        canvas.restoreToCount(save)
                    }
                    rendered[view] = true
                    diagnostic(view, "original LiquidToggle Compose active")
                    return@intercept result
                }
                // Record the replacement before touching the stock canvas. If initialization
                // or shader compilation fails, the native switch is drawn unmodified.
                val node = try {
                    prepare(view, geometry)
                } catch (error: Throwable) {
                    if (diagnostics.add("render:" + error.javaClass.name)) {
                        android.util.Log.e("LiquidBarSwitch", "Native switch render failed", error)
                        HookEnv.log("Native switch render failed", error)
                    }
                    null
                } ?: run {
                    rendered.remove(view)
                    return@intercept chain.proceed()
                }
                val save = canvas.save()
                nested.set(true)
                val result = try {
                    canvas.clipOutRect(geometry.stockLeft, geometry.stockTop, geometry.stockRight, geometry.stockBottom)
                    chain.proceed()
                } finally {
                    nested.remove()
                    canvas.restoreToCount(save)
                }
                canvas.drawRenderNode(node)
                rendered[view] = true
                diagnostic(view, "crystal drawn via " + method.name)
                result
        }
        if (handle == null) { hookedDraws.remove(method); return 0 }
        report("Hooked ${method.declaringClass.name}.${method.name}")
        return 1
    }

    private fun hookTouch(type: Class<*>) {
        val method = type.findMethod("onTouchEvent") {
            it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java))
        } ?: return
        if (method.declaringClass == View::class.java || !hookedTouches.add(method)) return
        if (method.intercept { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            val event = chain.args.firstOrNull() as? MotionEvent ?: return@intercept chain.proceed()
            if (touchNested.get() == true || !active || !supported(view)) return@intercept chain.proceed()
            touchNested.set(true)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> visualTouches[view] = view.isEnabled
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> visualTouches[view] = false
            }
            try {
                // SecQSSwitch implements its own click and touch policy. Observe
                // presentation state only, never dispatch a synthetic click here.
                if (systemUiDetails && isQuickPanelDetail(view)) return@intercept chain.proceed()
                // A successfully hosted Compose toggle owns the gesture; never click it twice.
                if (originalCompose && runCatching { SettingsComposeToggle.touch(view, event) }.getOrDefault(false)) {
                    tapDowns.remove(view)
                    return@intercept true
                }
                if (!singleTap || !view.isEnabled || !rendered.containsKey(view) || !SettingsToggleLayout.isLabelFree(view) ||
                    (deviceCareHost && !view.isClickable)) {
                    tapDowns.remove(view)
                    return@intercept chain.proceed()
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        tapDowns.remove(view)
                        if (event.x >= 0f && event.x < view.width && event.y >= 0f && event.y < view.height) {
                            tapDowns[view] = TapDown(event.x, event.y, event.getPointerId(0))
                        }
                        val result = chain.proceed()
                        if (tapDowns.containsKey(view)) true else result
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val tap = tapDowns[view]
                        if (tap != null) {
                            val i = event.findPointerIndex(tap.pointer)
                            val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
                            if (i < 0 || kotlin.math.abs(event.getX(i)-tap.x) > slop ||
                                kotlin.math.abs(event.getY(i)-tap.y) > slop) tap.moved = true
                        }
                        chain.proceed()
                    }
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                        tapDowns[view]?.moved = true
                        chain.proceed()
                    }
                    MotionEvent.ACTION_UP -> {
                        val tap = tapDowns.remove(view)
                        val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
                        if (tap != null && !tap.moved && event.getPointerId(0) == tap.pointer &&
                            kotlin.math.abs(event.x-tap.x) <= slop && kotlin.math.abs(event.y-tap.y) <= slop &&
                            event.x >= 0f && event.x < view.width && event.y >= 0f && event.y < view.height) {
                            // Cancel the stock gesture, then dispatch exactly one native click.
                            // This also covers the expanded space outside the stock thumb.
                            val cancel = MotionEvent.obtain(event)
                            try {
                                cancel.action = MotionEvent.ACTION_CANCEL
                                chain.proceedWithArgs { it[0] = cancel }
                            } finally { cancel.recycle() }
                            view.performClick()
                            view.postInvalidateOnAnimation()
                            true
                        } else chain.proceed()
                    }
                    MotionEvent.ACTION_CANCEL -> { tapDowns.remove(view); chain.proceed() }
                    else -> chain.proceed()
                }
            } finally {
                touchNested.remove()
                if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL) view.postInvalidateOnAnimation()
            }
        } == null) hookedTouches.remove(method)
    }

    private fun prepare(view: View, geometry: Geometry): RenderNode? {
        if (view.width <= 0 || view.height <= 0) return null
        val node = recordings.getOrPut(view) { RenderNode("LiquidBarSwitch") }
        node.setPosition(0, 0, view.width, view.height)
        val recording = node.beginRecording()
        val ok = try { render(view, recording, geometry) } finally { node.endRecording() }
        return if (ok) node else null
    }

    internal fun directSettingsEnabled(): Boolean = (discover || systemUiDetails) && active
    internal fun switchesEnabled(): Boolean = active
    private fun reserveFullSize(view: View): Boolean = discover || (systemUiDetails && isQuickPanelDetail(view))

    private fun isQuickPanelDetail(view: View): Boolean {
        if (!systemUiDetails) return false
        if (view.javaClass.name == "com.android.systemui.qs.SecQSSwitch") return true
        var parent = view.parent
        while (parent is View) {
            if (parent.javaClass.name in setOf("com.android.systemui.qs.SecQSDetail", "com.android.systemui.qs.SecQSDetailContentView", "com.android.systemui.qs.SecQSSwitchPreference")) return true
            parent = parent.parent
        }
        return false
    }
    internal fun greenSwitches(): Boolean = green
    internal fun singleTapEnabled(): Boolean = singleTap
    internal fun glassTintAmount(): Float = glassTint

    private fun readSwitchOptions() {
        fun option(key: String, default: Boolean): Boolean = runCatching {
            remote?.getBoolean(key, default) ?: ModulePrefs.boolean(key, default)
        }.getOrDefault(default)
        glassTint = GlobalGlassTint.fraction(runCatching {
            remote?.getFloat(PrefKeys.GLOBAL_GLASS_TINT,0f) ?: ModulePrefs.float(PrefKeys.GLOBAL_GLASS_TINT,0f)
        }.getOrDefault(0f))
        green = option(PrefKeys.SWITCH_COLOR_GREEN, false)
        singleTap = option(PrefKeys.SWITCH_SINGLE_TAP, true)
        if (!singleTap) tapDowns.clear()
    }

    fun refresh() {
        main.post {
            active = runCatching(enabled).getOrDefault(false)
            readSwitchOptions()
            report("preference refresh active=$active")
            seen.keys.toList().forEach { view ->
                if (reserveFullSize(view) && active && view.isAttachedToWindow) SettingsToggleLayout.request(view)
                view.invalidate()
            }
            if (!active) {
                if (discover || systemUiDetails) {
                    if (originalCompose) runCatching { SettingsComposeToggle.clear() }
                    SettingsToggleLayout.clear()
                }
                tapDowns.clear()
                visualTouches.clear()
                rendered.clear()
                states.values.forEach { it.dispose() }; states.clear()
                recordings.values.forEach { it.discardDisplayList() }; recordings.clear()
            }
        }
    }

    private data class Geometry(val left: Float, val top: Float, val width: Float, val height: Float,
        val stockLeft: Float, val stockTop: Float, val stockRight: Float, val stockBottom: Float)

    private fun diagnostic(view: View, reason: String) {
        val key = view.javaClass.name + ": " + reason
        if (diagnostics.add(key)) report(key)
    }

    private fun report(message: String) {
        android.util.Log.i("LiquidBarSwitch", message)
        HookEnv.log("LiquidBarSwitch: $message")
    }

    private fun isSwitchClass(type: Class<*>): Boolean {
        var current: Class<*>? = type
        while (current != null) {
            if (current.name in supportedNames) return true
            current = current.superclass
        }
        return false
    }

    private fun supported(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        var recognized = false
        while (type != null) {
            if (type.name in supportedNames) { recognized = true; break }
            type = type.superclass
        }
        val name = view.javaClass.name
        if (!recognized) {
            if (!discover || !view.javaClass.simpleName.contains("Switch", ignoreCase = true)) return false
            val cls = view.javaClass
            // Only recognize a real thumb/track widget; never style arbitrary checkboxes.
            if (cls.findField("mThumbDrawable") == null ||
                listOf("mTrackDrawable", "mTrackOnDrawable", "mTrackOffDrawable").none { cls.findField(it) != null }) return false
        }
        return (discover && (recognized || isSwitchClass(view.javaClass))) ||
            (systemUiDetails && recognized && isQuickPanelDetail(view)) || name in supportedNames || name.startsWith("com.android.settings.") ||
            name.startsWith("com.android.settingslib.") ||
            name.startsWith("com.samsung.android.settings.") ||
            name.startsWith("androidx.appcompat.widget.Sesl") ||
            name.startsWith("com.samsung.android.widget.")
    }

    private fun geometry(view: View): Geometry? {
        if (view !is Checkable || view.width <= 0 || view.height <= 0) return null
        // Preserve meaningful Material thumb icons/decorations rather than
        // silently erasing them in the replacement.
        if (view.javaClass.name == "com.google.android.material.materialswitch.MaterialSwitch" &&
            (view.field("thumbIconDrawable") != null || view.field("trackDecorationDrawable") != null)) {
            diagnostic(view,"Material switch has icon/decoration; stock preserved")
            return null
        }
        // syncSwitchView$1 sets text/state descriptions even when the thumb
        // draws no text. Samsung onDraw actually consults mOnLayout/mOffLayout.
        val onLayout = view.field("mOnLayout") as? Layout
        val offLayout = view.field("mOffLayout") as? Layout
        if (view.field("mShowText") != false &&
            listOfNotNull(onLayout, offLayout).any { it.text.isNotBlank() && it.width > 0 }) {
            diagnostic(view, "visible thumb text; stock preserved")
            return null
        }
        val tracks = listOfNotNull(
            view.field("mTrackDrawable") as? Drawable,
            view.field("mTrackOnDrawable") as? Drawable,
            view.field("mTrackOffDrawable") as? Drawable,
            (view as? Switch)?.trackDrawable,
            view.call("getTrackDrawable") as? Drawable
        ).distinct()
        val thumb = ((view as? Switch)?.thumbDrawable ?: view.field("mThumbDrawable") ?: view.call("getThumbDrawable")) as? Drawable
            ?: return null
        if (tracks.isEmpty()) {
            diagnostic(view, "no native track drawables")
            return null
        }
        fun number(name: String) = (view.field(name) as? Number)?.toInt()
        val fieldBounds = listOf(number("mSwitchLeft"), number("mSwitchTop"),
            number("mSwitchRight"), number("mSwitchBottom"))
        fun valid(rect: Rect): Boolean = !rect.isEmpty && rect.left >= 0 && rect.top >= 0 &&
            rect.right <= view.width && rect.bottom <= view.height
        val stock = if (fieldBounds.all { it != null }) Rect(
            fieldBounds[0]!!, fieldBounds[1]!!, fieldBounds[2]!!, fieldBounds[3]!!)
            else Rect()
        val drawableBounds = Rect()
        tracks.forEach { if (valid(it.bounds)) drawableBounds.union(it.bounds) }
        // Samsung may use separate on/off tracks and set bounds only in draw().
        val available = if (valid(stock)) stock else drawableBounds.takeIf(::valid) ?: run {
            diagnostic(view, "invalid native bounds")
            return null
        }
        val mask = Rect(available)
        if (valid(drawableBounds)) mask.union(drawableBounds)
        if (valid(thumb.bounds)) mask.union(thumb.bounds)
        val density = view.resources.displayMetrics.density
        if (available.width() < 18f*density || available.height() < 8f*density) {
            diagnostic(view, "native switch too small")
            return null
        }
        // In Settings the stock drawable is only a mask, not the sizing authority.
        // A label-free switch reserves space independently of Samsung's mSwitchWidth.
        val fullSize = reserveFullSize(view) && SettingsToggleLayout.isLabelFree(view)
        // Wait for the reserved layout instead of painting a tiny replacement
        // during the first native measure pass. Stock remains fully visible.
        if (fullSize && view.width < ToggleSpec.TRACK_W*density-1f) {
            diagnostic(view,"awaiting full-size switch layout")
            return null
        }
        val maxWidth = if (fullSize) view.width.toFloat() else available.width().toFloat()
        val maxHeight = if (fullSize) view.height.toFloat() else available.height().toFloat()
        val width = minOf(maxWidth, ToggleSpec.TRACK_W*density,
            maxHeight*ToggleSpec.TRACK_W/ToggleSpec.TRACK_H)
        val height = width * ToggleSpec.TRACK_H / ToggleSpec.TRACK_W
        // Preserve the accessory alignment for unusually wide MATCH_PARENT widgets.
        val centered = fullSize && view.width <= 120f*density
        val left = if (centered) (view.width-width)/2f
            else if (fullSize && view.layoutDirection == View.LAYOUT_DIRECTION_RTL) available.left.toFloat().coerceIn(0f, view.width-width)
            else if (fullSize) (available.right-width).coerceIn(0f, view.width-width)
            else if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) available.left.toFloat()
            else available.right-width
        val top = if (fullSize) (view.height-height)/2f else (available.top+available.bottom-height)/2f
        if (fullSize && width >= ToggleSpec.TRACK_W*density-1f) {
            diagnostic(view, "full 64x28dp layout")
        }
        return Geometry(left, top, width, height, mask.left.toFloat(), mask.top.toFloat(),
            mask.right.toFloat(), mask.bottom.toFloat())
    }

    private fun render(view: View, canvas: Canvas, g: Geometry): Boolean {
        val checked = (view as Checkable).isChecked
        val raw = ((view.field("mThumbPosition") as? Number)?.toFloat()
            ?: if (checked) 1f else 0f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: return false
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val gesture = visualTouches[view]
        val dragging = view.isEnabled && gesture != false && (view.field("mTouchMode") as? Number)?.toInt() == 2
        val held = view.isEnabled && (gesture ?: (view.isPressed || dragging))
        val animate = view.isEnabled && ValueAnimator.areAnimatorsEnabled()
        val now = SystemClock.uptimeMillis()
        val motion = states[view] ?: NativeToggleMotion(checked).also { state ->
            states[view] = state
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    tapDowns.remove(v)
                    visualTouches.remove(v)
                    rendered.remove(v)
                    bound.remove(v)
                    retried.remove(v)
                    states.remove(v)?.dispose()
                    recordings.remove(v)?.discardDisplayList()
                    if (originalCompose) SettingsComposeToggle.remove(v)
                    v.removeOnAttachStateChangeListener(this)
                }
            })
        }
        motion.update(checked, held, dragging, raw, now, animate)
        val animation = motion.sample()
        val fraction = if (animate) animation.value.coerceIn(0f,1f) else if (checked) 1f else 0f
        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val resolved = runCatching { SurfaceBehind.color(view) }.getOrDefault(Color.TRANSPARENT)
        val base = if (Color.alpha(resolved) > 0) ColorUtils.setAlphaComponent(resolved, 255)
            else if (night) Color.BLACK else Color.WHITE
        val track = runCatching {
            val palette = if (discover || night) DarkPalette else LightPalette
            lerp(palette.toggleTrack, androidx.compose.ui.graphics.Color(if (green) ToggleSpec.GREEN_ON else ToggleSpec.BLUE_ON), fraction).toArgb()
        }.getOrElse {
            // Host Compose libraries may differ; use the same endpoint colors.
            ColorUtils.blendARGB(if (discover || night) 0x5C787880 else 0x33787878,
                if (green) ToggleSpec.GREEN_ON else ToggleSpec.BLUE_ON, fraction)
        }
        val tintedTrack = ColorUtils.setAlphaComponent(track,
            (GlobalGlassTint.opacity(Color.alpha(track)/255f,glassTint)*255f).toInt().coerceIn(0,255))
        val opacity = if (view.isEnabled) 1f else .38f
        paint.color = tintedTrack
        paint.alpha = (Color.alpha(tintedTrack)*opacity).toInt()
        val radius = g.height / 2f
        canvas.drawRoundRect(g.left, g.top, g.left+g.width, g.top+g.height, radius, radius, paint)
        motion.optics.draw(canvas,g.left,g.top,g.width,g.height,fraction,
            if (animate) animation.pressProgress else 0f,
            if (animate) animation.scaleX else 1f, if (animate) animation.scaleY else 1f,
            if (animate) animation.velocity else 0f, tintedTrack, base, opacity, rtl,
            view.width.toFloat(),view.height.toFloat(),glassTint)
        if (animate && motion.moving(now)) view.postInvalidateOnAnimation()
        return true
    }

    private val supportedNames = setOf("android.widget.Switch", "android.widget.SeslSwitch",
        "androidx.appcompat.widget.SwitchCompat", "androidx.appcompat.widget.SeslSwitchCompat",
        "androidx.appcompat.widget.SeslToggleSwitch", "com.samsung.android.widget.SemSwitch",
        "com.samsung.android.settings.widget.SecSwitch", "com.android.settings.widget.ToggleSwitch",
        "com.google.android.material.materialswitch.MaterialSwitch",
        "com.google.android.material.switchmaterial.SwitchMaterial", "com.android.systemui.qs.SecQSSwitch")
}
