@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER", "SoonBlockedPrivateApi")
package com.backbar.crystal.xposed

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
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
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

internal object TabSlots {
    const val MARGIN_DP = 20
    const val SURFACE_DP = 58
    const val CANVAS_DP = 106

    fun top(nativeTop: Int, nativeHeight: Int, canvasHeight: Int) =
        nativeTop + (nativeHeight - canvasHeight) / 2

    fun hit(x: Float, y: Float, width: Int, height: Int, density: Float): Boolean {
        val margin = maxOf(MARGIN_DP*density, (width - 510f*density)/2f)
        return x in margin..(width-margin) &&
            kotlin.math.abs(y-height/2f) <= SURFACE_DP*density/2f
    }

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
            // The vendor floating container clips animated descendants to its
            // pill. Mount beside the page, never inside the subtree being sampled.
            val parent = v.rootView.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
            var page: View = v
            while (page.parent !== parent) page = page.parent as? View ?: return
            if (page === v || page is Bar) return
            if (!v.isAttachedToWindow || v.id == View.NO_ID ||
                v.resources.getResourceEntryName(v.id) != (if (phone) "tab_layout" else "tabs")) return
            val old = (0 until parent.childCount).map { parent.getChildAt(it) }
                .filterIsInstance<Bar>().firstOrNull { it.host === v }
            if (old != null) {
                if (!enabled() || !old.alive() || old.page !== page) parent.removeView(old) else return
            }
            if (enabled()) {
                val canvasHeight = (TabSlots.CANVAS_DP * v.resources.displayMetrics.density).roundToInt()
                parent.addView(Bar(v,phone,page), FrameLayout.LayoutParams(-1,canvasHeight,Gravity.TOP))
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

    private class Bar(val host: ViewGroup, val dialer: Boolean, val page: View) : FrameLayout(host.context),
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

        private val nativeLocation = IntArray(2)
        private val layerLocation = IntArray(2)
        private val pageLocation = IntArray(2)
        private val visibleArea = android.graphics.Rect()
        private var pageFrame by mutableIntStateOf(0)
        private var drawingPage = false
        private var touching by mutableStateOf(false)
        private var revision by mutableIntStateOf(0)
        private var lastRequest = -1
        private val reconcile = Runnable {
            // A vendor can consume a click without changing its selected page.
            // Reset the lens only on a declined release, never during a new drag.
            if (hidden && !touching && selected != lastRequest) revision++
        }

        private fun position(): Boolean {
            if (!host.getGlobalVisibleRect(visibleArea) || visibleArea.height() < host.height*.9f) return false
            host.getLocationInWindow(nativeLocation)
            getLocationInWindow(layerLocation)
            val target = TabSlots.top(nativeLocation[1],host.height,height)
            val delta = target-layerLocation[1]
            if (delta != 0) translationY += delta.toFloat()
            if (delta != 0 || page.isDirty) pageFrame++
            return true
        }

        // Only replay the sibling page into Glasmio's local hardware layer.
        // No screen capture, bitmap, app-window overlay or recursive root draw.
        private fun paintPage(canvas: android.graphics.Canvas) {
            if (!hidden || drawingPage || !canvas.isHardwareAccelerated ||
                page.parent !== parent || !page.isShown) return
            val checkpoint = canvas.save()
            drawingPage = true
            try {
                getLocationInWindow(layerLocation)
                page.getLocationInWindow(pageLocation)
                canvas.clipRect(0,0,width,height)
                canvas.translate((pageLocation[0]-layerLocation[0]).toFloat(),
                    (pageLocation[1]-layerLocation[1]).toFloat())
                page.draw(canvas)
            } catch (error: Throwable) {
                post { disable(error) }
            } finally {
                canvas.restoreToCount(checkpoint)
                drawingPage = false
            }
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                if (!hidden || !TabSlots.hit(event.x,event.y,width,height,density)) return false
                removeCallbacks(reconcile)
                touching = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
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
                CompositionLocalProvider(LocalGlasmioIconResolver provides icons) {
                    GlasmioTheme {
                        val background = LocalGlassColors.current.groupedBackground
                        GlasmioBackdropHost(
                            modifier = Modifier.fillMaxSize(),
                            sampledContentClipped = true,
                            sampledContent = { source ->
                                Box(Modifier.fillMaxSize().drawWithContent {
                                    if (drawContext.graphicsLayer === source.graphicsLayer) {
                                        @Suppress("UNUSED_VARIABLE") val frame = pageFrame
                                        drawRect(background)
                                        paintPage(drawContext.canvas.nativeCanvas)
                                    }
                                })
                            },
                            overlayContent = { source ->
                                Box(Modifier.fillMaxSize().padding(horizontal = TabSlots.MARGIN_DP.dp),
                                    contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    key(revision) {
                                        GlasmioNavigationBar(
                                            items = items, selectedKey = selected, onSelected = ::select,
                                            onReselect = ::select, onExpand = {},
                                            compactProgress = remember { mutableFloatStateOf(0f) },
                                            compactSize = 56.dp, backdrop = source,
                                            style = GlasmioNavigationBarStyle.Portrait,
                                            modifier = Modifier.widthIn(max = 510.dp).fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        )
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
            pageFrame++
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
                width <= 0 || height <= 0 || host.width == 0 || host.height == 0 || !position() ||
                host.childCount != 1 || (!hidden && host.transitionAlpha != 1f)) return false
            val strip = host.getChildAt(0) as? ViewGroup ?: return false
            val n = strip.childCount
            val current = selectedMethod.invoke(host) as? Int ?: return false
            if (!TabSlots.supports(dialer,n,current) || countMethod.invoke(host) != n ||
                width < (n * 46 + 2 * TabSlots.MARGIN_DP) * density) return false
            for (i in 0 until n) {
                val tab = strip.getChildAt(i)
                if (!tab.isShown || !tab.isEnabled || tab.width <= 0) return false
            }
            if (row !== strip) {
                removeCallbacks(reconcile)
                row = strip
                items = destinations(strip)
            }
            if (selected != current) pageFrame++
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
                if (page.parent !== parent || !host.isAttachedToWindow || host.rootView !== rootView) {
                    showBar(false)
                    post { (parent as? ViewGroup)?.removeView(this) }
                } else showBar(update())
            }.onFailure { disable(it) }
            return true
        }
    }
}
