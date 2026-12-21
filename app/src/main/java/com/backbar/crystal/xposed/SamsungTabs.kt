@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER", "SoonBlockedPrivateApi")
package com.backbar.crystal.xposed

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.translate
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import android.view.*
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.*
import androidx.savedstate.*
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

internal object TabSlots {
    // Reserve room on each side for the 16dp lift, spring overshoot and rim.
    fun bleed(density: Float) = (22f * density).roundToInt()
    fun scale(phone: Boolean, widthDp: Float) =
        if (phone) (widthDp / 245f).coerceIn(.84f,.92f)
        else (widthDp / 312f).coerceIn(.78f,.91f)

    // Don't guess at carrier-specific Phone layouts or manufacture destinations.
    fun supports(phone: Boolean, count: Int, selected: Int) =
        count == (if (phone) 3 else 4) && selected in 0 until count
}

internal object SamsungTabs {
    const val PHONE = "com.samsung.android.dialer"
    const val CLOCK = "com.sec.android.app.clockpackage"
    private val hosts = ArrayList<WeakReference<ViewGroup>>()
    private var installed = false
    private var phone = false
    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(if (phone) PrefKeys.PHONE_TABS else PrefKeys.CLOCK_TABS,false)

    fun install(pkg: String) {
        if (installed) return
        phone = pkg == PHONE
        val type = HookEnv.findClass(if (phone) "$PHONE.tab.view.TabLayout" else "$CLOCK.common.view.ClockTabLayout") ?: return
        val base = type.superclass ?: return
        fun watch(v: ViewGroup) {
            if (!type.isInstance(v)) return
            hosts.removeAll { it.get() == null }
            if (hosts.none { it.get() === v }) hosts.add(WeakReference(v))
            v.post { sync(v) }
        }
        // Both vendor hosts inherit their attach callback from a Material tab strip.
        base.hookAllAfter("onAttachedToWindow") { chain,_ ->
            (chain.thisObject as? ViewGroup)?.let { watch(it) }
        }
        type.hookAllAfter(if (phone) "setTabLayoutListener" else "setup") { chain,_ ->
            (chain.thisObject as? ViewGroup)?.let { watch(it) }
        }
        ModulePrefs.addListener {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                hosts.mapNotNull { it.get() }.forEach { sync(it) }
            }
        }
        installed = true
    }

    private fun sync(v: ViewGroup) {
        runCatching {
            val parent = v.parent as? FrameLayout ?: return
            if (!v.isAttachedToWindow || v.id == View.NO_ID ||
                v.resources.getResourceEntryName(v.id) != (if (phone) "tab_layout" else "tabs")) return
            val old = (0 until parent.childCount).map { parent.getChildAt(it) }
                .filterIsInstance<Bar>().firstOrNull { it.host === v }
            if (old != null) {
                if (!enabled() || !old.alive()) parent.removeView(old) else return
            }
            if (enabled()) {
                parent.addView(Bar(v,phone), FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            }
        }.onFailure { HookEnv.log("Tab bar kept native",it) }
    }

    // The host app and module can load different AndroidX versions. Keep the
    // composition, saved state and frame clock local to this one strip.
    private class Owners : SavedStateRegistryOwner, ViewModelStoreOwner {
        override val lifecycle = LifecycleRegistry(this)
        override val viewModelStore = ViewModelStore()
        private val controller = SavedStateRegistryController.create(this)
        override val savedStateRegistry get() = controller.savedStateRegistry
        init {
            controller.performAttach()
            controller.performRestore(null)
            lifecycle.currentState = Lifecycle.State.RESUMED
        }
        fun close() {
            lifecycle.currentState = Lifecycle.State.DESTROYED
            viewModelStore.clear()
        }
    }

    private class Bar(val host: ViewGroup, val dialer: Boolean) : FrameLayout(host.context),
        ViewTreeObserver.OnPreDrawListener {
        private val access = context.getSystemService(AccessibilityManager::class.java)
        private val countMethod = host.javaClass.getMethod("getTabCount")
        private val selectedMethod = host.javaClass.getMethod("getSelectedTabPosition")
        private val density = resources.displayMetrics.density
        private var row: ViewGroup? = null
        private var selected by mutableIntStateOf(0)
        private var items by mutableStateOf(emptyList<GlasmioTabItem<Int>>())
        private var owners: Owners? = null
        private var scope: CoroutineScope? = null
        private var recomposer: Recomposer? = null
        private var surface: ComposeView? = null
        private var hidden = false
        private var failed = false
        private var ready = false
        private val icons = GlasmioIconResolver { name ->
            when (name) {
                SfSymbol.SquareStack.systemName -> Icons.Filled.Dialpad
                SfSymbol.Clock.systemName -> Icons.Filled.Schedule
                SfSymbol.PersonFilled.systemName -> Icons.Filled.Person
                SfSymbol.ClockFilled.systemName -> Icons.Filled.Alarm
                SfSymbol.Layers.systemName -> Icons.Filled.Public
                SfSymbol.ArrowClockwise.systemName -> Icons.Filled.Timer
                SfSymbol.InfoCircle.systemName -> Icons.Filled.HourglassEmpty
                else -> MaterialGlasmioIconResolver.resolve(name)
            }
        }

        init {
            clipChildren = false
            clipToPadding = false
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            visibility = INVISIBLE
        }

        fun alive() = !failed

        private val bleed = TabSlots.bleed(density)
        private var reflection by mutableFloatStateOf(.5f)
        private var touching by mutableStateOf(false)
        private var revision by mutableIntStateOf(0)
        private var lastRequest = -1
        private val reconcile = Runnable {
            // A vendor can consume a click without changing its selected page.
            // Reset the lens only on a declined release, never during a new drag.
            if (hidden && !touching && selected != lastRequest) revision++
        }

        override fun onMeasure(w: Int, h: Int) {
            // The vendor parent stays wrap_content. Only the drawing surface
            // extends beyond its hit box, so the dial button never moves.
            val widthPx = resolveSize(host.measuredWidth,w)
            val heightPx = resolveSize(host.measuredHeight,h)
            setMeasuredDimension(widthPx,heightPx)
            surface?.measure(MeasureSpec.makeMeasureSpec(widthPx+2*bleed,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(heightPx+2*bleed,MeasureSpec.EXACTLY))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            surface?.layout(-bleed,-bleed,r-l+bleed,b-t+bleed)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                removeCallbacks(reconcile)
                touching = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            if (touching) reflection = (event.x / width.coerceAtLeast(1)).coerceIn(0f,1f)
            val consumed = super.dispatchTouchEvent(event)
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP ||
                (action == MotionEvent.ACTION_DOWN && !consumed)) {
                touching = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return consumed
        }

        private fun label(v: View): String? {
            if (v is TextView) return v.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
            if (v is ViewGroup) for (i in 0 until v.childCount) {
                label(v.getChildAt(i))?.let { return it }
            }
            return null
        }

        private fun destinations(strip: ViewGroup): List<GlasmioTabItem<Int>> {
            val labels = if (dialer) listOf("Keypad","Recents","Contacts")
                else listOf("Alarm","World clock","Stopwatch","Timer")
            val symbols = if (dialer) listOf(SfSymbol.SquareStack,SfSymbol.Clock,SfSymbol.PersonFilled)
                else listOf(SfSymbol.ClockFilled,SfSymbol.Layers,SfSymbol.ArrowClockwise,SfSymbol.InfoCircle)
            return symbols.mapIndexed { i,s ->
                GlasmioTabItem(i,label(strip.getChildAt(i)) ?: labels[i],s)
            }
        }

        private fun select(index: Int) {
            runCatching {
                val strip = row ?: return
                if (!hidden || !host.isShown || !host.isEnabled || strip.parent !== host ||
                    !TabSlots.supports(dialer,strip.childCount,index)) return
                val tab = strip.getChildAt(index)
                if (tab.isShown && tab.isEnabled) {
                    lastRequest = index
                    tab.performClick()
                    removeCallbacks(reconcile)
                    postDelayed(reconcile,500L)
                }
                invalidate()
            }.onFailure { disable(it) }
        }

        private fun mount() {
            val owner = Owners().also { owners = it }
            val ui = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.CurrentThread +
                CoroutineExceptionHandler { _,t -> post { disable(t) } })
            scope = ui
            val engine = Recomposer(ui.coroutineContext)
            recomposer = engine
            ui.launch { engine.runRecomposeAndApplyChanges() }
            val view = ComposeView(context)
            surface = view
            view.setViewTreeLifecycleOwner(owner)
            view.setViewTreeViewModelStoreOwner(owner)
            view.setViewTreeSavedStateRegistryOwner(owner)
            view.setParentCompositionContext(engine)
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            view.clipChildren = false
            view.setContent {
                val ambient = LocalDensity.current
                val night = isSystemInDarkTheme()
                val light = remember(night) {
                    Brush.verticalGradient(if (night) listOf(Color(0x9952687C),Color(0x84303C48),
                        Color(0x8A202A34),Color(0x9E526172)) else listOf(Color(0xAAFFFFFF),
                        Color(0x88DAEDFF),Color(0x88F3F8FF),Color(0x99FFFFFF)))
                }
                // Refraction needs a nonempty source, even over a flat keypad.
                // Keep the glyph plane live and let the Samsung surface show through.
                val glint = remember {
                    Brush.radialGradient(listOf(Color.White.copy(alpha=.28f),Color.Transparent))
                }
                val source = rememberCanvasBackdrop {
                    drawRect(light)
                    if (touching) {
                        val radius = size.height*.68f
                        translate(size.width*reflection-radius,-radius*.8f) {
                            drawRect(glint,size=androidx.compose.ui.geometry.Size(radius*2,radius*2))
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment = androidx.compose.ui.Alignment.Center) {
                    val available = (constraints.maxWidth-2*bleed).coerceAtLeast(1)
                    val scale = TabSlots.scale(dialer,available / ambient.density)
                    val local = remember(ambient,scale) { Density(ambient.density*scale,ambient.fontScale) }
                    CompositionLocalProvider(LocalDensity provides local, LocalGlasmioIconResolver provides icons) {
                        GlasmioTheme(appearance = io.github.neoruaa.glasmio.core.GlassAppearance(
                            liquidGlassEnabled = true, reduceTransparency = false, glassDiffusion = 0f
                        )) {
                            GlasmioBackdropProvider(source) {
                                key(revision) {
                                    GlasmioNavigationBar(
                                        items = items, selectedKey = selected, onSelected = ::select,
                                        onReselect = ::select, onExpand = {},
                                        compactProgress = remember { mutableFloatStateOf(0f) },
                                        compactSize = NavigationBarSurfaceHeight,
                                        style = GlasmioNavigationBarStyle.Portrait,
                                        modifier = Modifier.width(with(local) { available.toDp() })
                                    )
                                }
                            }
                        }
                    }
                }
                SideEffect { if (!ready) { ready = true; invalidate() } }
            }
            addView(view,LayoutParams(-1,-1))
        }

        private fun showBar(show: Boolean) {
            if (show == hidden) return
            if (!show) {
                removeCallbacks(reconcile)
                if (touching) parent?.requestDisallowInterceptTouchEvent(false)
                touching = false
            }
            hidden = show
            host.transitionAlpha = if (show) 0f else 1f
            visibility = if (show) VISIBLE else INVISIBLE
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            viewTreeObserver.addOnPreDrawListener(this)
        }
        override fun onDetachedFromWindow() {
            if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
            showBar(false)
            failed = true
            runCatching { surface?.disposeComposition() }
            recomposer?.cancel()
            scope?.cancel()
            owners?.close()
            super.onDetachedFromWindow()
        }
        private fun disable(t: Throwable) {
            if (failed) return
            failed = true
            showBar(false)
            HookEnv.log("Restoring Samsung tabs",t)
            post { (parent as? ViewGroup)?.removeView(this) }
        }

        private fun update(): Boolean {
            if (failed || !host.isShown || !host.isEnabled || host.alpha < .98f ||
                !isHardwareAccelerated || access?.isTouchExplorationEnabled == true ||
                width <= 0 || height <= 0 || host.width != width || host.height == 0 ||
                host.childCount != 1 || (!hidden && host.transitionAlpha != 1f)) return false
            val strip = host.getChildAt(0) as? ViewGroup ?: return false
            val n = strip.childCount
            val current = selectedMethod.invoke(host) as? Int ?: return false
            if (!TabSlots.supports(dialer,n,current) || countMethod.invoke(host) != n ||
                width < n * 46 * density) return false
            for (i in 0 until n) {
                val tab = strip.getChildAt(i)
                if (!tab.isShown || !tab.isEnabled || tab.width <= 0) return false
            }
            if (row !== strip) {
                removeCallbacks(reconcile)
                row = strip
                items = destinations(strip)
            }
            selected = current
            if (surface == null) {
                post { if (isAttachedToWindow && !failed && surface == null)
                    runCatching { mount() }.onFailure { disable(it) } }
                return false
            }
            return ready && surface!!.width > 0 && surface!!.height > 0
        }

        override fun onPreDraw(): Boolean {
            runCatching {
                if (host.parent !== parent) {
                    showBar(false)
                    post { (parent as? ViewGroup)?.removeView(this) }
                } else showBar(update())
            }.onFailure { disable(it) }
            return true
        }
    }
}
