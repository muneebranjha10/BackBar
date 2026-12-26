@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER", "SoonBlockedPrivateApi")
package com.backbar.crystal.xposed

import androidx.compose.ui.graphics.nativeCanvas
import android.view.*
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.runtime.*
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.*
import androidx.savedstate.*
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import com.backbar.crystal.ui.components.SamsungTabGlass
import com.backbar.crystal.ui.components.samsungTabItems
import com.backbar.crystal.ui.components.SAMSUNG_GLASS_MARGIN
import kotlinx.coroutines.*
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

internal object TabSlots {
    const val MARGIN_DP = SAMSUNG_GLASS_MARGIN
    const val SURFACE_DP = 58
    const val CANVAS_DP = 106

    fun top(nativeTop: Int, nativeHeight: Int, canvasHeight: Int) =
        nativeTop + (nativeHeight - canvasHeight) / 2

    fun hit(x: Float, y: Float, width: Int, height: Int, density: Float): Boolean {
        val margin = maxOf(MARGIN_DP*density, (width - 510f*density)/2f)
        return x in margin..(width-margin) &&
            kotlin.math.abs(y-height/2f) <= SURFACE_DP*density/2f
    }

    fun refreshRate(rates: FloatArray): Float =
        rates.filter { it.isFinite() && it in 1f..120.5f }.maxOrNull()?.coerceAtMost(120f) ?: 0f

    // Don't guess at carrier-specific Phone layouts or manufacture destinations.
    fun supports(phone: Boolean, count: Int, selected: Int) =
        count == (if (phone) 3 else 4) && selected in 0 until count
}

// Snapshot failures are local to the optional background and never change routing.
internal class TabCaptureGate {
    private var busy = false
    private var next = 0L
    private var failures = 0
    // Backoff belongs to the old page/window, not to a new visible session.
    fun resume() {
        failures = 0
        next = 0L
    }
    fun delay(now: Long) = (next-now).coerceAtLeast(0L)
    fun begin(now: Long): Boolean {
        if (busy || now < next) return false
        busy = true
        return true
    }
    fun capture(clock: () -> Long, render: () -> Unit, fallback: () -> Unit) {
        val start = clock()
        if (!begin(start)) return
        var ok = false
        try {
            render()
            ok = true
        } catch (_: RuntimeException) {
            fallback()
        } finally {
            val end = clock()
            finish(end,ok,end-start)
        }
    }
    private fun finish(now: Long, success: Boolean, cost: Long) {
        busy = false
        failures = if (success) 0 else minOf(failures+1,4)
        next = now + when {
            !success -> 250L shl (failures-1)
            // Scheduling is already coalesced to one callback per vsync.
            // Protect scrolling if software replay uses too much of an 8.3ms frame.
            cost >= 8 -> 64L
            cost >= 4 -> 16L
            cost >= 3 -> 8L
            else -> 0L
        }
    }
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
        // Resolve the same classes that the first composition will use while
        // Samsung inflates its activity. No View/Looper initialization off-main.
        if (enabled()) Thread({
            val loader = SamsungTabs::class.java.classLoader
            for (name in listOf(
                "androidx.compose.ui.platform.ComposeView",
                "androidx.compose.ui.platform.AndroidComposeView",
                "androidx.compose.runtime.ComposerImpl",
                "androidx.compose.runtime.Recomposer",
                "androidx.compose.ui.node.LayoutNode",
                "io.github.neoruaa.glasmio.ui.GlassBottomBarKt",
                "io.github.neoruaa.glasmio.ui.NavigationTabMotion",
                "io.github.neoruaa.glasmio.glass.GlassBackdropKt",
                "io.github.neoruaa.glasmio.glass.NativeControlLensKt"
            )) runCatching { Class.forName(name,false,loader) }
        }, "LiquidBar-Tabs").start()
        fun watch(v: ViewGroup) {
            if (!type.isInstance(v)) return
            hosts.removeAll { it.get() == null }
            if (hosts.none { it.get() === v }) hosts.add(WeakReference(v))
            // Setup may precede attachment. Join the first global layout rather
            // than posting the entire mount until after the first rendered frame.
            if (!v.isAttachedToWindow) return
            if (!v.isLaidOut || v.isLayoutRequested) {
                v.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        val tree = v.viewTreeObserver
                        if (tree.isAlive) tree.removeOnGlobalLayoutListener(this)
                        if (v.isAttachedToWindow) sync(v)
                    }
                })
            } else v.post { sync(v) }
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
                val bar = Bar(v,phone,page)
                parent.addView(bar, FrameLayout.LayoutParams(-1,canvasHeight,Gravity.TOP))
                bar.prepare()
                // A child inserted during global layout otherwise starts at 0x0.
                val w = parent.width - parent.paddingLeft - parent.paddingRight
                if (w > 0 && v.height > 0) {
                    bar.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(canvasHeight,View.MeasureSpec.EXACTLY))
                    bar.layout(parent.paddingLeft,parent.paddingTop,parent.paddingLeft+w,parent.paddingTop+canvasHeight)
                    bar.onPreDraw()
                }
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
        private val gate = TabCaptureGate()
        private var pending = false
        private val cleanupHandler = android.os.Handler(android.os.Looper.getMainLooper())
        private val expire = Runnable { if (!isAttachedToWindow) disposeBar() }
        private val scrollListener = ViewTreeObserver.OnScrollChangedListener { requestSample() }
        private var rate = 0f
        private fun refreshHint() {
            val screen = display ?: return
            val mode = screen.mode
            val rates = screen.supportedModes.filter {
                it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight
            }.map { it.refreshRate }.toFloatArray()
            rate = TabSlots.refreshRate(rates)
            if (rate > 0f) {
                setRequestedFrameRate(rate)
                surface?.setRequestedFrameRate(rate)
                surface?.getChildAt(0)?.setRequestedFrameRate(rate)
            }
        }
        private var front: android.graphics.Bitmap? = null
        private var spare: android.graphics.Bitmap? = null
        private val destination = android.graphics.Rect()
        private val filter = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        private val sampleTask = Runnable {
            pending = false
            sampleStrip()
        }
        private var mountPending = false
        private var touching by mutableStateOf(false)
        private var revision by mutableIntStateOf(0)
        private var lastRequest = -1
        private val reconcile = Runnable {
            // A vendor can consume a click without changing its selected page.
            // Reset the lens only on a declined release, never during a new drag.
            if (hidden && !touching && selected != lastRequest) revision++
        }

        private fun position(): Boolean {
            if (!host.getGlobalVisibleRect(visibleArea) || visibleArea.isEmpty) return false
            host.getLocationInWindow(nativeLocation)
            getLocationInWindow(layerLocation)
            val target = TabSlots.top(nativeLocation[1],host.height,height)
            val delta = target-layerLocation[1]
            if (delta != 0) translationY += delta.toFloat()
            if (delta != 0 || page.isDirty) requestSample()
            return true
        }

        private fun requestSample() {
            if (pending || failed || !hidden || !isAttachedToWindow || !isShown ||
                windowVisibility != VISIBLE) return
            pending = true
            val wait = gate.delay(android.os.SystemClock.uptimeMillis())
            if (wait == 0L) postOnAnimation(sampleTask) else postOnAnimationDelayed(sampleTask,wait)
        }

        private fun clearSample() {
            removeCallbacks(sampleTask)
            pending = false
            front = null
            spare = null
            pageFrame++
        }

        // One UI drawBlurEffect can re-enter DecorView while a RenderNode is
        // being recorded. Only draw the sibling on a software canvas, from a
        // separate main queue task, never from Glasmio's layer recording.
        private fun sampleStrip() {
            if (!hidden || failed || !isAttachedToWindow || !isShown ||
                windowVisibility != VISIBLE || !page.isShown || page.parent !== parent ||
                width <= 0 || height <= 0 || host.parent == null) return
            gate.capture(android.os.SystemClock::uptimeMillis, render = {
                val w = (width+2)/3
                val h = (height+2)/3
                val target = spare?.takeIf { it.width == w && it.height == h }
                    ?: android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888)
                target.eraseColor(0)
                val copy = android.graphics.Canvas(target)
                getLocationInWindow(layerLocation)
                page.getLocationInWindow(pageLocation)
                copy.scale(w.toFloat()/width,h.toFloat()/height)
                copy.clipRect(0,0,width,height)
                copy.translate((pageLocation[0]-layerLocation[0]).toFloat(),
                    (pageLocation[1]-layerLocation[1]).toFloat())
                page.draw(copy)
                spare = front
                front = target
                pageFrame++
            }, fallback = {
                // Hardware-only drawables cannot always be replayed in software.
                // Keep the live Glasmio glyph lens and a translucent base.
                if (front != null) { front = null; pageFrame++ }
            })
        }

        private fun drawSample(canvas: android.graphics.Canvas) {
            val image = front ?: return
            destination.set(0,0,width,height)
            canvas.drawBitmap(image,null,destination,filter)
        }

        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(visibility)
            if (!isAttachedToWindow) return
            if (visibility == VISIBLE) {
                gate.resume()
                refreshHint()
                requestSample()
                invalidate()
            } else {
                touching = false
                removeCallbacks(reconcile)
                clearSample()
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
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) requestSample()
            val consumed = super.dispatchTouchEvent(event)
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP ||
                (action == MotionEvent.ACTION_DOWN && !consumed)) {
                touching = false
                requestSample()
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

        private fun destinations(strip: ViewGroup) =
            samsungTabItems(dialer) { label(strip.getChildAt(it)) }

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

        // The adapter already knows the native destinations before measurement.
        // Build Compose in the attach task, without waiting for a second pre-draw.
        fun prepare() {
            if (failed || surface != null || !isAttachedToWindow) return
            runCatching {
                val strip = host.getChildAt(0) as? ViewGroup ?: return
                val current = selectedMethod.invoke(host) as? Int ?: return
                if (!TabSlots.supports(dialer,strip.childCount,current)) return
                items = destinations(strip)
                selected = current
                mount()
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
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner.lifecycle))
            view.clipChildren = false
            view.setContent {
                SamsungTabGlass(items, selected, ::select, revision = revision) {
                    @Suppress("UNUSED_VARIABLE") val frame = pageFrame
                    drawSample(drawContext.canvas.nativeCanvas)
                }
                SideEffect { if (!ready) { ready = true; invalidate() } }
            }
            addView(view,LayoutParams(-1,-1))
            refreshHint()
        }

        private fun showBar(show: Boolean) {
            if (show == hidden) {
                if (show && host.transitionAlpha != 0f) host.transitionAlpha = 0f
                return
            }
            if (!show) {
                removeCallbacks(reconcile)
                if (touching) parent?.requestDisallowInterceptTouchEvent(false)
                touching = false
            }
            hidden = show
            if (!show) clearSample()
            host.transitionAlpha = if (show) 0f else 1f
            visibility = if (show) VISIBLE else INVISIBLE
            if (show) { gate.resume(); requestSample() }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            cleanupHandler.removeCallbacks(expire)
            if (failed) return
            gate.resume()
            owners?.lifecycle?.currentState = Lifecycle.State.RESUMED
            viewTreeObserver.addOnPreDrawListener(this)
            viewTreeObserver.addOnScrollChangedListener(scrollListener)
            refreshHint()
        }
        override fun onDetachedFromWindow() {
            if (viewTreeObserver.isAlive) {
                viewTreeObserver.removeOnPreDrawListener(this)
                viewTreeObserver.removeOnScrollChangedListener(scrollListener)
            }
            showBar(false)
            removeCallbacks(reconcile)
            clearSample()
            mountPending = false
            // Preserve the composition only across a short same-window reattach.
            // Never retain a page sample or move Views between activities.
            if (!failed && parent != null && page.parent === parent && enabled()) {
                owners?.lifecycle?.currentState = Lifecycle.State.CREATED
                cleanupHandler.postDelayed(expire,3000L)
            } else disposeBar()
            super.onDetachedFromWindow()
        }
        private fun disposeBar() {
            cleanupHandler.removeCallbacks(expire)
            failed = true
            runCatching { surface?.disposeComposition() }
            recomposer?.cancel()
            scope?.cancel()
            owners?.close()
            owners = null
        }
        private fun disable(t: Throwable) {
            if (failed) return
            failed = true
            showBar(false)
            HookEnv.log("Restoring Samsung tabs",t)
            post { (parent as? ViewGroup)?.removeView(this) }
        }

        private fun update(): Boolean {
            if (failed || !host.isShown || host.alpha <= 0f ||
                !isHardwareAccelerated || access?.isTouchExplorationEnabled == true ||
                width <= 0 || height <= 0 || host.width == 0 || host.height == 0 || !position() ||
                host.childCount != 1 || (!hidden && host.transitionAlpha <= 0f)) return false
            val strip = host.getChildAt(0) as? ViewGroup ?: return false
            val n = strip.childCount
            val current = selectedMethod.invoke(host) as? Int ?: return false
            if (!TabSlots.supports(dialer,n,current) || countMethod.invoke(host) != n ||
                width < (n * 46 + 2 * TabSlots.MARGIN_DP) * density) return false
            for (i in 0 until n) {
                val tab = strip.getChildAt(i)
                if (!tab.isShown || tab.width <= 0) return false
            }
            if (row !== strip) {
                removeCallbacks(reconcile)
                row = strip
                items = destinations(strip)
            }
            if (selected != current) { clearSample(); gate.resume(); requestSample() }
            selected = current
            if (surface == null) {
                if (!mountPending) mountPending = post { mountPending = false; prepare() }
                return false
            }
            return ready && surface!!.width > 0 && surface!!.height > 0
        }

        override fun onPreDraw(): Boolean {
            runCatching {
                if (page.parent !== parent || !host.isAttachedToWindow || host.rootView !== rootView) {
                    showBar(false)
                    post {
                        if (page.parent !== parent || !host.isAttachedToWindow || host.rootView !== rootView)
                            (parent as? ViewGroup)?.removeView(this)
                    }
                } else showBar(update())
            }.onFailure { disable(it) }
            return true
        }
    }
}
