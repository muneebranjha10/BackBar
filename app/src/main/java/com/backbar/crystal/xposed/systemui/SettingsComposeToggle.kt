package com.backbar.crystal.xposed.systemui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.backbar.crystal.ui.components.liquid.LiquidToggle
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import com.backbar.crystal.ui.theme.DarkPalette
import com.backbar.crystal.ui.theme.LocalPalette
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Settings-only experimental direct host of the ORIGINAL LiquidToggle composable.
 * Native widget remains in place as the accessible/checked-state authority. The
 * overlay never becomes a separate accessibility or focus target. Only the native
 * widget's switch gesture is forwarded, and committed via native performClick().
 */
internal object SettingsComposeToggle {
    private const val TAG = "LiquidBarSwitch"
    private val entries = WeakHashMap<View, Entry>()
    private val failures = WeakHashMap<View, Boolean>()
    private val pending = WeakHashMap<View, Boolean>()
    private var unavailable = false
    private var session: Session? = null

    private class Owner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
        fun start() {
            controller.performAttach()
            controller.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        fun end() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }

    private class Session {
        private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob() +
            CoroutineExceptionHandler { _, error ->
                android.os.Handler(android.os.Looper.getMainLooper()).post { failAll(error) }
            })
        val recomposer = Recomposer(scope.coroutineContext)
        init { scope.launch { recomposer.runRecomposeAndApplyChanges() } }
        fun close() { recomposer.cancel(); scope.cancel() }
    }

    private class Surface(context: Context, private val entry: Entry) : FrameLayout(context) {
        override fun dispatchDraw(canvas: Canvas) {
            try {
                super.dispatchDraw(canvas)
                if (canvas.isHardwareAccelerated && entry.composed && !entry.ready) {
                    entry.ready = true
                    entry.host.postInvalidateOnAnimation()
                    Log.i(TAG, "Original LiquidToggle drew: " + entry.host.javaClass.name)
                }
            } catch (error: Throwable) {
                entry.ready = false
                entry.host.post { failAll(error) }
            }
        }
    }

    private class Entry(val host: View, val parent: ViewGroup, val owner: Owner) {
        val selected = mutableStateOf((host as Checkable).isChecked)
        val enabled = mutableStateOf(host.isEnabled)
        val green = mutableStateOf(NativeCrystalSwitch.greenSwitches())
        val glassTint = mutableStateOf(NativeCrystalSwitch.glassTintAmount())
        val reset = mutableStateOf(0)
        val backdropColor = mutableStateOf(AndroidColor.BLACK)
        val frame = Surface(host.context, this)
        val compose = ComposeView(host.context)
        var composed = false
        var ready = false
        var gesture = false
        var trackLeft = 0f
        var trackTop = 0f
        var trackWidth = 0
        var trackHeight = 0
        var margin = 0
        val detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { remove(v) }
        }
    }

    fun update(host: View, left: Float, top: Float, width: Float, height: Float): Boolean {
        if (unavailable || failures.containsKey(host) || !host.isAttachedToWindow ||
            host !is Checkable || !host.isHardwareAccelerated) return false
        val parent = host.parent as? ViewGroup ?: return false
        val density = host.resources.displayMetrics.density
        val w = (ToggleSpec.TRACK_W*density).roundToInt()
        val h = (ToggleSpec.TRACK_H*density).roundToInt()
        // Layout reservation is managed independently, including the native fallback.
        if (host.width < w || host.height < h) {
            // A recycled or compact row must stop drawing the previous overlay immediately.
            entries[host]?.let { previous ->
                previous.frame.visibility = View.INVISIBLE
                previous.ready = false
                previous.gesture = false
                host.post { if (entries[host] === previous) remove(host) }
            }
            return false
        }
        // Preserve exact dp size; align within the original accessible hit area.
        val x = (left+width/2f-w/2f).coerceIn(0f,(host.width-w).toFloat())
        val y = (top+height/2f-h/2f).coerceIn(0f,(host.height-h).toFloat())
        val entry = entries[host]
        if (entry == null) {
            if (pending.put(host,true) == null) host.post {
                pending.remove(host)
                if (!unavailable && host.isAttachedToWindow && NativeCrystalSwitch.directSettingsEnabled())
                    attach(host,parent,x,y,w,h)
            }
            return false
        }
        if (entry.parent !== parent) { remove(host); return false }
        sync(entry)
        place(entry,x,y,w,h)
        return entry.ready
    }

    private fun attach(host: View, parent: ViewGroup, x: Float, y: Float, w: Int, h: Int) {
        if (entries.containsKey(host) || host.parent !== parent || !host.isAttachedToWindow ||
            host.width < w || host.height < h) return
        try {
            val shared = session ?: Session().also { session = it }
            val owner = Owner()
            owner.start()
            val e = Entry(host,parent,owner)
            entries[host] = e
            host.addOnAttachStateChangeListener(e.detach)
            e.frame.clipChildren = false
            e.frame.clipToPadding = false
            e.frame.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            e.frame.isFocusable = false
            e.compose.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            e.compose.isFocusable = false
            e.frame.setViewTreeLifecycleOwner(owner)
            e.frame.setViewTreeSavedStateRegistryOwner(owner)
            e.compose.setViewTreeLifecycleOwner(owner)
            e.compose.setViewTreeSavedStateRegistryOwner(owner)
            e.compose.setParentCompositionContext(shared.recomposer)
            e.compose.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            e.frame.addView(e.compose, FrameLayout.LayoutParams(-1,-1))
            sync(e)
            e.compose.setContent {
                val dark = AndroidColor.luminance(e.backdropColor.value) < .35f
                val palette = if (dark) DarkPalette else com.backbar.crystal.ui.theme.LightPalette
                val green = if (dark) ToggleSpec.GREEN_ON else 0xFF34C759.toInt()
                val backdrop = rememberCanvasBackdrop(Color(e.backdropColor.value))
                CompositionLocalProvider(
                    LocalPalette provides palette.copy(toggleOn = Color(if (e.green.value) green else ToggleSpec.BLUE_ON)),
                    io.github.neoruaa.glasmio.core.LocalGlassColors provides io.github.neoruaa.glasmio.core.defaultGlassColors(dark),
                    io.github.neoruaa.glasmio.core.LocalGlassAppearance provides
                        io.github.neoruaa.glasmio.core.GlassAppearance(glassDiffusion = e.glassTint.value),
                    io.github.neoruaa.glasmio.glass.LocalGlassBackdrop provides backdrop,
                    com.backbar.crystal.ui.components.LocalControlsEnabled provides e.enabled.value
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        key(e.reset.value) {
                            LiquidToggle(e.selected.value, { desired ->
                                if (e.host.isEnabled && e.host.isAttachedToWindow) {
                                    val check = e.host as Checkable
                                    if (check.isChecked != desired) {
                                        // Never call setChecked directly: the original click listener
                                        // may reject or defer a Settings operation.
                                        e.host.performClick()
                                    }
                                    sync(e)
                                    if (check.isChecked != desired) e.reset.value++
                                }
                            }, backdrop)
                        }
                    }
                }
                SideEffect { e.composed = true }
            }
            place(e,x,y,w,h)
            parent.overlay.add(e.frame)
            // Force initial measurement/layout for ViewGroupOverlay, which does not
            // participate in the parent's normal layout pass.
            place(e,x,y,w,h)
            e.frame.invalidate()
            host.invalidate()
        } catch (error: Throwable) {
            failures[host] = true
            Log.e(TAG, "Original LiquidToggle host failed; using native renderer",error)
            remove(host)
        }
    }

    private fun sync(e: Entry) {
        e.selected.value = (e.host as Checkable).isChecked
        e.enabled.value = e.host.isEnabled
        e.green.value = NativeCrystalSwitch.greenSwitches()
        e.glassTint.value = NativeCrystalSwitch.glassTintAmount()
        e.compose.alpha = 1f
        val color = runCatching { SurfaceBehind.color(e.host) }.getOrDefault(AndroidColor.TRANSPARENT)
        e.backdropColor.value = if (AndroidColor.alpha(color)>0)
            color or 0xff000000.toInt() else
            if (e.host.resources.configuration.uiMode and 0x30 == 0x20) AndroidColor.BLACK else AndroidColor.WHITE
        e.compose.layoutDirection = e.host.layoutDirection
    }

    private fun place(e: Entry, x: Float, y: Float, w: Int, h: Int) {
        val margin = (12f*e.host.resources.displayMetrics.density).roundToInt()
        e.trackLeft = x; e.trackTop = y; e.trackWidth = w; e.trackHeight = h; e.margin = margin
        val left = e.host.left - e.parent.scrollX + e.host.translationX.roundToInt() + x.roundToInt()-margin
        val top = e.host.top - e.parent.scrollY + e.host.translationY.roundToInt() + y.roundToInt()-margin
        val width = w+2*margin; val height = h+2*margin
        if (e.frame.measuredWidth != width || e.frame.measuredHeight != height || e.frame.isLayoutRequested) {
            e.frame.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
        }
        if (e.frame.left != left || e.frame.top != top || e.frame.width != width ||
            e.frame.height != height || e.frame.isLayoutRequested)
            e.frame.layout(left,top,left+width,top+height)
    }

    fun touch(host: View, event: MotionEvent): Boolean {
        val e = entries[host] ?: return false
        if (!e.ready || !host.isEnabled) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            e.gesture = event.x >= e.trackLeft && event.x <= e.trackLeft+e.trackWidth &&
                event.y >= e.trackTop && event.y <= e.trackTop+e.trackHeight
            if (!e.gesture) return false
        }
        if (!e.gesture) return false
        val copy = MotionEvent.obtain(event)
        return try {
            copy.offsetLocation(e.margin-e.trackLeft,e.margin-e.trackTop)
            val handled = e.compose.dispatchTouchEvent(copy)
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !handled) e.gesture = false
            val consume = e.gesture
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
                e.gesture = false
            consume
        } catch (error: Throwable) {
            val consume = e.gesture && event.actionMasked != MotionEvent.ACTION_DOWN
            e.gesture = false
            host.post { failures[host]=true; remove(host) }
            Log.e(TAG,"Original toggle gesture failed",error)
            consume
        } finally { copy.recycle() }
    }

    fun remove(host: View) {
        pending.remove(host)
        entries.remove(host)?.let { e ->
            e.ready = false
            host.removeOnAttachStateChangeListener(e.detach)
            runCatching { e.compose.disposeComposition() }
            runCatching { e.parent.overlay.remove(e.frame) }
            runCatching { e.owner.end() }
        }
        host.invalidate()
        if (entries.isEmpty()) { session?.close(); session=null }
    }

    fun clear() {
        entries.keys.toList().forEach { remove(it) }
        pending.clear()
        failures.clear()
    }

    private fun failAll(error: Throwable) {
        unavailable = true
        Log.e(TAG,"Compose hosting unavailable in Settings; native fallback retained",error)
        clear()
    }
}
