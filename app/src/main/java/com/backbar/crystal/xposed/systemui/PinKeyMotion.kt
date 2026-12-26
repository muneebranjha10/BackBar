package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.Transformation
import android.widget.LinearLayout
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.report.HookReporter
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Observe only keyguard view lifecycle and native pressed appearance. The
 * key spring uses a drawing matrix and the native grid keeps its own
 * input path. Never read PIN contents or replace Samsung controls.
 */
internal object PinKeyMotion : View.OnAttachStateChangeListener {
    private const val KG = "com.android.keyguard."
    private const val SAMSUNG_PANEL = KG + "KeyguardSecPINView"
    private const val SAMSUNG_KEY = KG + "SecNumPadKey"
    private val roots = setOf(SAMSUNG_PANEL, KG + "KeyguardPINView")
    private val buttons = setOf(SAMSUNG_KEY, KG + "NumPadKey")
    // Samsung may give the bouncer and the keyguard separate windows.
    private val shade = WeakHashMap<View, Boolean>()
    private val separateGlyphs = WeakHashMap<View,Boolean>()
    private val glyphAttach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (v.display?.displayId != 0) return
            separateGlyphs[v] = true
            session?.let { it.layoutChanged = true; it.root.postInvalidateOnAnimation() }
        }
        override fun onViewDetachedFromWindow(v: View) {
            separateGlyphs.remove(v)
            session?.let { it.layoutChanged = true; it.root.postInvalidateOnAnimation() }
        }
    }
    private val known = WeakHashMap<ViewGroup, Boolean>()
    // Window visibility may change after the Samsung callbacks. Watch layout
    // only for the lifetime of the attached panel, with no polling while idle.
    private class LayoutWatch(root: ViewGroup) : ViewTreeObserver.OnGlobalLayoutListener {
        private val owner = WeakReference(root)
        override fun onGlobalLayout() = safe {
            val panel = owner.get() ?: return@safe
            if (session?.root === panel) session?.layoutChanged = true
            else if (enabled() && visible(panel)) observe(panel, false)
        }
    }
    private val watches = WeakHashMap<ViewGroup, LayoutWatch>()
    private val main = Handler(Looper.getMainLooper())
    // The attached view tree owns its listener. A process-wide strong
    // reference here could retain a detached keyguard window after rotation.
    private var active: WeakReference<Session>? = null
    private var session: Session?
        get() = active?.get()
        set(value) { active = value?.let { WeakReference(it) } }
    private var failed = false
    private var fallbackAttempt = false
    private val retryGlass: Runnable = Runnable {
        if (failed && !fallbackAttempt && enabled()) {
            failed = false
            fallbackAttempt = true
            safe { known.keys.toList().firstOrNull(::visible)?.let { observe(it, false) } }
        }
    }

    fun install(): Int {
        if (buttons.none { HookEnv.findClass(it) != null }) return 0
        val panels = roots.mapNotNull { HookEnv.findClass(it) }
        if (panels.isEmpty()) return 0
        var count = 0
        for (name in listOf("com.android.systemui.biometrics.UdfpsKeyguardView",
                "com.android.systemui.keyguard.ui.view.DeviceEntryIconView")) {
            HookEnv.findClass(name)?.declaredConstructors?.forEach { ctor ->
                ctor.intercept { chain ->
                    val value = chain.proceed()
                    runCatching {
                        val icon = chain.thisObject as? View ?: return@runCatching
                        icon.removeOnAttachStateChangeListener(glyphAttach)
                        icon.addOnAttachStateChangeListener(glyphAttach)
                    }
                    value
                }
            }
        }
        val shadeType = HookEnv.findClass("com.android.systemui.shade.NotificationShadeWindowView")
        for (event in listOf("onAttachedToWindow","onFinishInflate")) {
            shadeType.hookAllAfter(event) { chain, _ ->
                (chain.thisObject as? View)?.let { shade[it] = true }
            }
        }
        val bases = listOf("KeyguardSecPinBasedInputView", "KeyguardPinBasedInputView")
            .mapNotNull { HookEnv.findClass(KG + it) }
        for (type in (panels + bases).distinct()) {
            for (method in listOf("onFinishInflate", "onAttachedToWindow", "onVisibilityChanged",
                    "onWindowVisibilityChanged", "startAppearAnimation", "onLayout")) {
                count += type.hookAllAfter(method) { chain, _ ->
                    val v = chain.thisObject as? ViewGroup ?: return@hookAllAfter
                    if (v.javaClass.name in roots) safe { observe(v, method == "startAppearAnimation") }
                }
            }
        }
        // Some builds inherit every layout method on the root. Limit this
        // fallback to the two specific key classes and their exact PIN parent.
        for (name in buttons) {
            count += HookEnv.findClass(name).hookAllAfter("onLayout") { chain, _ ->
                val key = chain.thisObject as? View ?: return@hookAllAfter
                if (key.javaClass.name in buttons) safe {
                    val panel = panelOf(key)
                    if (panel != null) {
                        if (session?.root !== panel) observe(panel, false)
                        else if (session?.waitingForLayout == true) session?.layoutChanged = true
                    }
                }
            }
        }
        // One UI can rebuild a key and replace its background when the theme
        // or orientation changes, without replacing the PIN panel.
        count += HookEnv.findClass(SAMSUNG_KEY).hookAllAfter("updateViewStyle") { chain, _ ->
            val key = chain.thisObject as? View ?: return@hookAllAfter
            if (key.javaClass.name == SAMSUNG_KEY) safe {
                val panel = panelOf(key) ?: return@safe
                if (session?.root === panel) session?.rescan = true
                else observe(panel, false)
            }
        }
        // This is the native controller's dedicated, parameterless animation.
        // Let the OEM finish starting its own feedback first. Only decorate
        // this exact phone PIN panel, never SIM, work or alternate screens.
        val feedback = HookEnv.findClass(KG + "KeyguardPinBasedInputViewController")
        if (feedback?.declaredMethods?.any { it.name == "startErrorAnimation" &&
                it.parameterCount == 0 && it.returnType == Void.TYPE } == true) {
            count += feedback.hookAllAfter("startErrorAnimation") { chain, _ ->
                if (chain.args.isEmpty()) safe {
                    val current = session ?: return@safe
                    if (chain.thisObject.field("mView") === current.root) current.showDrop()
                }
            }
        }
        runCatching { PinBackground.install() }
        runCatching { PinLockArtwork.install() }
        HookReporter.pinSetting(GlassConfig.enabled && GlassConfig.pinKeyMotion)
        DozeTracker.addListener(::refresh)
        return count
    }

    private fun panelOf(v: View): ViewGroup? {
        var parent = v.parent as? ViewGroup
        while (parent != null) {
            if (parent.javaClass.name in roots) return parent
            parent = parent.parent as? ViewGroup
        }
        return null
    }

    private inline fun safe(block: () -> Unit) {
        if (failed || Looper.myLooper() != Looper.getMainLooper()) return
        try {
            block()
        } catch (_: Throwable) {
            failed = true
            runCatching { stop() }
            // One isolated layout failure can be a transient OEM theme rebuild.
            // Retry the native geometry once. Never touch credential handling.
            if (!fallbackAttempt) {
                main.removeCallbacks(retryGlass)
                main.postDelayed(retryGlass,160L)
            } else HookReporter.broken("PinKeyMotion.visual")
        }
    }

    private fun enabled() = GlassConfig.enabled && GlassConfig.pinKeyMotion &&
        !DozeTracker.isDozing

    private fun visible(root: ViewGroup) = root.isAttachedToWindow && root.isShown &&
        root.windowVisibility == View.VISIBLE && root.display?.displayId == 0

    // Explicitly exclude every visible PIN panel from the stack gesture
    // surface, even when the decorative key effect is turned off.
    fun showingPanel(): Boolean = known.keys.any { visible(it) }

    // Samsung can preinflate the bouncer behind the clock with alpha zero.
    // Keep gesture exclusion conservative, but don't hide visual effects for
    // an offscreen or fully transparent PIN panel.
    fun coversClock(): Boolean = known.keys.any { panel ->
        if (!visible(panel) || panel.width <= 0 || panel.height <= 0) return@any false
        var node: View? = panel
        while (node != null) {
            if (node.alpha <= .01f || node.visibility != View.VISIBLE) return@any false
            node = node.parent as? View
        }
        panel.getGlobalVisibleRect(android.graphics.Rect())
    }

    private fun observe(root: ViewGroup, replay: Boolean) {
        if (known.put(root, true) == null) root.addOnAttachStateChangeListener(this)
        if (root.isAttachedToWindow && !watches.containsKey(root)) {
            val watch = LayoutWatch(root)
            root.viewTreeObserver.addOnGlobalLayoutListener(watch)
            watches[root] = watch
        }
        if (enabled() && root.isAttachedToWindow) LockGlassAsset.watch(root.context)
        if (!enabled() || !visible(root)) {
            if (session?.root === root) stop()
            return
        }
        // Never replace native key visuals until a real optical source is ready.
        if (IosNotificationCards.lockFrame(root) == null) {
            if (session?.root === root) stop()
            return
        }
        if (session?.root === root) {
            if (replay) session?.restartEntrance()
            return
        }
        stop()
        val next = Session(root)
        session = next
        next.attach()
    }

    override fun onViewAttachedToWindow(v: View) {
        if (v.javaClass.name !in roots) return
        main.removeCallbacks(retryGlass)
        failed = false
        fallbackAttempt = false
        safe { observe(v as ViewGroup, false) }
    }
    override fun onViewDetachedFromWindow(v: View) {
        val watch = watches.remove(v as ViewGroup)
        if (watch != null) runCatching {
            v.viewTreeObserver.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(watch)
        }
        safe { if (session?.root === v) stop() }
    }

    fun refresh() {
        main.post {
            if (failed || !enabled()) {
                main.removeCallbacks(retryGlass)
                failed = false
                fallbackAttempt = false
            }
            safe {
                HookReporter.pinSetting(GlassConfig.enabled && GlassConfig.pinKeyMotion)
                if (!enabled() || session?.ios != GlassConfig.iosPin) stop()
                if (enabled()) {
                    val panels = known.keys.filter(::visible)
                    val front = panels.firstOrNull { it.alpha > .01f && it.getGlobalVisibleRect(android.graphics.Rect()) }
                    (front ?: panels.firstOrNull())?.let { observe(it, false) }
                }
            }
        }
    }

    fun onBackdropChanged() = safe {
        // A selected image is decoded asynchronously. Recheck previously
        // deferred keypads, including after the user removes the selection.
        if (enabled() && known.keys.any { visible(it) }) {
            refresh()
            // A failed first decode or a deferred layout can leave the
            // native keys cached. Rebind when a real texture arrives.
            session?.root?.postInvalidateOnAnimation()
        }
        session?.let { current ->
            runCatching { PinBackground.recheck(current.root) }
            current.refreshGlass()
        }
    }

    // Rebind the texture on the next draw. Keep the RuntimeShader, key
    // geometry, labels and spring state alive between video frames.
    fun onLiveTexture() = safe {
        if (session == null && enabled() && known.keys.any { visible(it) }) refresh()
        session?.takeIf { enabled() && visible(it.root) }?.refreshGlass(release = false)
    }

    private fun stop() {
        val previous = session
        session = null
        previous?.detach()
    }

    // Clip only the drawing of keyguard glyphs. Never touch sensor input,
    // enrollment, visibility flags, authentication or the emergency controls.
    // Descendants injected by a theme into the icon host inherit its clip.
    private class PinGlyphMask(private val panel: ViewGroup) {
        private val ids = listOf("udfps_lockscreen_fp", "udfps_keyguard_fp_bg",
            "keyguard_fingerprint_icon", "alternate_bouncer_udfps_icon_view",
            "device_entry_icon_view", "device_entry_icon_fg", "device_entry_icon_bg",
            "udfps_animation_view_internal", "udfps_aod_fp", "lock_udfps_aod_fp",
            "fingerprint_icon", "keyguard_udfps_icon", "fingerprint_icon_view")
            .map { PinPanelFit.systemId(panel, it) }.filter { it > 0 }.toIntArray()
        private class Item(val view: View, var previous: android.graphics.Rect?)
        private val items = ArrayList<Item>()
        private val empty = android.graphics.Rect()
        private val bounds = android.graphics.Rect()
        private val xy = IntArray(2)
        private var scanned = false
        private var scanAfter = 0L

        private fun matches(v: View): Boolean {
            if (v.id in ids) return true
            val name = v.javaClass.name.substringAfterLast('.')
            return name == "UdfpsKeyguardView" || name == "DeviceEntryIconView" ||
                name.endsWith("FingerprintIconView", true) || name.endsWith("UdfpsIconView", true)
        }

        private fun scan(v: View, window: View) {
            if (v.visibility != View.VISIBLE) return
            if (v.height in 1..(window.height / 4) && v.width in 1..(window.width / 2) &&
                matches(v)) {
                v.getLocationOnScreen(xy)
                val h = window.resources.displayMetrics.heightPixels
                if (xy[1] + v.height / 2 > h / 2 && items.none { it.view === v }) {
                    items.add(Item(v, v.clipBounds))
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) scan(v.getChildAt(i), window)
        }

        fun update(rescan: Boolean) {
            if (!coversClock() || panel.alpha <= 0f || panel.width <= 0 || panel.height <= 0) {
                restore()
                return
            }
            val now = android.os.SystemClock.uptimeMillis()
            if (rescan || !scanned || (items.isEmpty() && now >= scanAfter)) {
                restore()
                val window = panel.rootView
                scan(window, window)
                for (other in shade.keys.toList()) {
                    if (other.rootView !== window && other.isAttachedToWindow && other.isShown &&
                        other.display?.displayId == 0) scan(other, other.rootView)
                }
                // UDFPS can be hosted by a small, separate sensor window.
                // Measure the glyph against the full PIN display in that case.
                for (glyph in separateGlyphs.keys.toList()) {
                    if (glyph.isAttachedToWindow && glyph.isShown && glyph.display?.displayId == 0 &&
                        glyph.rootView !== window) scan(glyph,window)
                }
                scanAfter = now + 500L
                scanned = true
            }
            for (i in items.indices) {
                val item = items[i]
                val v = item.view
                if (!v.isAttachedToWindow) { scanned = false; continue }
                if (!v.getClipBounds(bounds) || bounds != empty) {
                    item.previous = v.clipBounds
                    v.clipBounds = empty
                }
            }
        }

        fun restore() {
            scanned = false
            for (item in items) {
                val v = item.view
                if (v.getClipBounds(bounds) && bounds == empty) v.clipBounds = item.previous
            }
            items.clear()
        }
    }

    private class Session(val root: ViewGroup) : ViewTreeObserver.OnPreDrawListener {
        private val glyphs = PinGlyphMask(root)
        private val tree = root.viewTreeObserver
        private val keys = ArrayList<Key>(10)
        private val optics = LockGlass()
        val ios = GlassConfig.iosPin
        private val fit = PinPanelFit(ios)
        private val footer = if (ios) PinFooter(root) else null
        private val drop = PinDrop(root)
        private var delete: Key? = null
        private val boxId = PinPanelFit.systemId(root, "password_entry_box")
        private val deleteId = PinPanelFit.systemId(root, "delete_button")
        private var generation = LockWallpaperTracker.generation

        fun refreshGlass(release: Boolean = true) {
            generation = LockWallpaperTracker.generation
            if (release) optics.release()
            keys.forEach { it.view.invalidate() }
        }

        fun showDrop() {
            if (!ValueAnimator.areAnimatorsEnabled() || materialOnly ||
                !enabled() || !visible(root) || root.javaClass.name != SAMSUNG_PANEL ||
                keys.size != 10 || boxId == 0 || accessibility?.isTouchExplorationEnabled == true) return
            // iOS uses the platform error shake, without ColorOS particles.
            if (ios) return
            val box = root.findViewById<View>(boxId) as? ViewGroup ?: return
            val first = keys.minByOrNull { it.top }?.view ?: return
            val xy = IntArray(2)
            root.getLocationOnScreen(xy)
            val y = xy[1]
            first.getLocationOnScreen(xy)
            drop.start(box, (xy[1] - y).toFloat())
        }

        private val accessibility = root.context.getSystemService(AccessibilityManager::class.java)
        var layoutChanged = false
        private var enter = true
        var rescan = false
        var waitingForLayout = true
            private set
        private val retry = PinMeasureRetry()
        private var materialOnly = false
        private var preferNative = fallbackAttempt

        fun restartEntrance() {
            enter = true
            retry.reset()
        }

        private fun restoreReadableLayout() {
            preferNative = true
            nativeGlass()
            root.postInvalidateOnAnimation()
        }

        // A custom grid needs a precise fit. The material only needs all ten
        // real phone keys and visible native labels, at their own coordinates.
        private fun nativeGlass() {
            resetKeys()
            enter = false
            rescan = false
            waitingForLayout = !preferNative
            nativeArrival = false
            materialOnly = true
            collect(root,0)
            val ok = PinMaterialPolicy.canDecorate(
                root.javaClass.name in roots,
                root.rootView.width in 1 until root.rootView.height,
                keys.size, keys.all { key ->
                    val v = key.view as? ViewGroup
                    v != null && v.javaClass.name in buttons &&
                        (0 until v.childCount).any { i ->
                            val child = v.getChildAt(i)
                            child.isShown && child.width > 0 && child.height > 0 &&
                                (child is android.widget.TextView || child is android.widget.ImageView)
                        }
                })
            // On unverified native spacing keep the glow inside each
            // key and preserve the original clipping and touch geometry.
            if (!ok) {
                keys.clear()
                waitingForLayout = true
            }
            HookReporter.pinLayout(if (ok) "native_glass" else "unavailable")
        }
        private val unclipped = ArrayList<ViewGroup>(6)
        private var nativeArrival = false
        private var lastWidth = 0
        private var lastHeight = 0

        private fun allowOverflow(group: ViewGroup) {
            if (group.clipChildren) {
                unclipped.add(group)
                group.clipChildren = false
            }
        }

        private fun resetKeys() {
            fit.restore()
            drop.stop()
            delete?.clear()
            delete = null
            keys.forEach { runCatching { it.clear() } }
            keys.clear()
            for (group in unclipped.asReversed()) runCatching {
                if (!group.clipChildren) group.clipChildren = true
            }
            unclipped.clear()
        }

        // Only change layout after validating the complete portrait phone grid.
        private fun fitSamsungGrid(): Boolean {
            if (root.javaClass.name != SAMSUNG_PANEL || keys.size != 10 ||
                keys.any { it.view.javaClass.name != SAMSUNG_KEY }) return false
            val rows = keys.groupBy { it.view.parent }
            if (!PinKeyFrames.samsungRows(rows.values.map { it.size })) return false
            val grid = rows.keys.firstOrNull()?.parent as? LinearLayout ?: return false
            if (grid.orientation != LinearLayout.VERTICAL || grid.childCount != 4) return false
            val lines = rows.keys.filterIsInstance<LinearLayout>()
            if (lines.size != 4 || lines.any { it.parent !== grid ||
                    it.orientation != LinearLayout.HORIZONTAL }) return false
            val button = lines.last().findViewById<View>(deleteId) ?: return false
            if (button.javaClass.name != KG + "NumPadButton" || button.parent !== lines.last()) return false
            if (!fit.fit(root, grid, lines)) return false
            delete = Key(button, keys.last().top, optics, drop, ios, deleting = true)
            val growth = fit.maxGrowth
            delete?.growth = minOf(.085f, growth)
            for (key in keys) {
                key.growth = growth
                val row = lines.indexOfFirst { key.view.parent === it }
                key.topRow = row == 0
                key.row = row
                // Follow actual on-screen order, including right-to-left layouts.
                key.column = if (row == 3) 1 else keys.count {
                    it.view.parent === key.view.parent && it.view.left < key.view.left
                }
            }
            lines.forEach(::allowOverflow)
            allowOverflow(grid)
            (grid.parent as? LinearLayout)?.let(::allowOverflow)
            return true
        }

        // First draw can precede wallpaper readiness. Retry the whole pad
        // together, with a bounded lifetime even on a protected background.
        private var retryIndex = 0
        private val delays = longArrayOf(180L, 750L, 1600L)
        private val retryGlass = object : Runnable {
            override fun run() {
                if (session !== this@Session || !enabled() || !visible(root)) return
                if (keys.size == 10 && keys.all { it.hasLens() }) return
                keys.forEach { it.view.invalidate() }
                retryIndex++
                if (retryIndex < delays.size) root.postDelayed(this, delays[retryIndex])
            }
        }

        fun attach() {
            runCatching { PinBackground.begin(root) }
            runCatching { PinLockArtwork.showPanel(root) }
            root.postDelayed(retryGlass, delays[0])
            tree.addOnPreDrawListener(this)
            root.postInvalidateOnAnimation()
        }

        fun detach() {
            runCatching { footer?.clear() }
            runCatching { PinLockArtwork.clear() }
            runCatching { PinBackground.end(root) }
            glyphs.restore()
            root.removeCallbacks(retryGlass)
            try {
                if (tree.isAlive) tree.removeOnPreDrawListener(this)
            } finally {
                optics.release()
                resetKeys()
            }
        }

        private fun collect(v: View, top: Int) {
            if (v.visibility != View.VISIBLE) return
            if (v.javaClass.name in buttons) {
                // The normal and themed keys use the same Samsung key view.
                // Require real measured controls before assigning the new layout.
                if (v.width > 0 && v.height > 0) {
                    keys.add(Key(v, top, optics, drop, ios))
                }
            } else if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    val child = v.getChildAt(i)
                    collect(child, top + child.top)
                }
            }
        }

        override fun onPreDraw(): Boolean {
            safe {
                if (session !== this || !enabled() || !visible(root) ||
                    accessibility?.isTouchExplorationEnabled == true) {
                    if (session === this) stop()
                    return@safe
                }
                runCatching { PinBackground.update(root) }
                glyphs.update(layoutChanged || rescan || enter)
                if (root.width == 0 || root.height == 0 || root.alpha <= 0f) return@safe
                // Samsung can replace a single themed key without replacing
                // the panel or reporting a new size. Retire the entire old set.
                if (keys.any { !it.view.isAttachedToWindow || !it.view.isShown ||
                        it.view.width <= 0 || it.view.height <= 0 || panelOf(it.view) !== root }) {
                    rescan = true
                }
                val resized = lastWidth != root.width || lastHeight != root.height
                if (resized) {
                    retry.reset()
                    preferNative = fallbackAttempt
                }
                val layoutRetry = !enter && !rescan && !resized &&
                    retry.afterLayout(waitingForLayout, layoutChanged)
                if (enter || rescan || resized || layoutRetry) {
                    // Consume this real layout signal before trying the fit.
                    // Our own cleanup may request layout, so the retry budget
                    // bounds even a continuously incompatible OEM variant.
                    layoutChanged = false
                    // A delayed first measurement must still play the entrance.
                    val firstFit = waitingForLayout
                    resetKeys()
                    lastWidth = root.width
                    lastHeight = root.height
                    rescan = false
                    collect(root, 0)
                    // The first pre-draw can precede the last row's layout.
                    // Retry briefly, then wait for a layout callback. Never
                    // animate a partial pad or report it as fully drawn.
                    waitingForLayout = keys.size < 10
                    if (waitingForLayout && retry.afterIncompleteMeasure()) {
                        rescan = true
                        root.postInvalidateOnAnimation()
                        return@safe
                    }
                    if (keys.size != 10) {
                        enter = false
                        keys.clear()
                        HookReporter.pinLayout("unavailable")
                        return@safe
                    }
                    if (preferNative || !runCatching { fitSamsungGrid() }.getOrDefault(false)) {
                        if (fit.invalidLabels) preferNative = true
                        nativeGlass()
                    } else {
                        materialOnly = false
                        layoutChanged = false
                        retry.reset()
                        if (firstFit) enter = true
                        HookReporter.pinLayout(when {
                            !fit.previewTypeface -> "font_fallback"
                            fit.adjusted -> "adjusted"
                            else -> "reference"
                        })
                        nativeArrival = (root.field("mAppearAnimator") as? android.animation.Animator)?.isStarted == true
                    }
                } else if (layoutChanged && !materialOnly && keys.isNotEmpty()) {
                    layoutChanged = false
                    if (!fit.refresh()) {
                        if (fit.invalidLabels) { restoreReadableLayout(); return@safe }
                        resetKeys()
                        rescan = true
                        root.postInvalidateOnAnimation()
                        return@safe
                    }
                }
                if (!materialOnly && keys.isNotEmpty() && !fit.verifyLabels()) {
                    restoreReadableLayout()
                    return@safe
                }
                footer?.let { actions ->
                    runCatching {
                        if (keys.size == 10) actions.update() else actions.clear()
                    }.onFailure { runCatching { actions.clear() } }
                }
                if (generation != LockWallpaperTracker.generation) {
                    generation = LockWallpaperTracker.generation
                    refreshGlass()
                }
                for (key in keys) key.render(enter, nativeArrival, materialOnly)
                delete?.render(enter, nativeArrival)
                enter = false
            }
            // Never hold or cancel a platform frame.
            return true
        }
    }

    private class Key(val view: View, val top: Int, val optics: LockGlass, private val drop: PinDrop,
                      val ios: Boolean, val deleting: Boolean = false) {
        var row = 3
        var column = 1
        var topRow = false
        var growth = 0f
        private var pose = PinKeyFrames.rest
        private var pressed = false
        private var pressOrigin = PinKeyFrames.rest
        private var downTimeMs = 0f
        private var material: PinGlassKey? = null
        private var original: Drawable? = null
        private var recoil: Drawable? = null
        private var motion: Animation? = null
        private val rate = com.backbar.crystal.xposed.hook.MotionRate()
        private var lightAnimation: ValueAnimator? = null

        fun hasLens() = material?.hasLens == true

        fun render(entering: Boolean, nativeArrival: Boolean, nativePad: Boolean = false) {
            if (!view.isAttachedToWindow || !view.isShown ||
                view.isAccessibilityFocused || view.width <= 0 || view.height <= 0) {
                clear()
                return
            }
            val previous = material
            if (previous != null && !deleting && view.background !== previous) {
                // Samsung changed style. Retire only our own visual state.
                clear()
            }
            val glass = material ?: PinGlassKey(view, optics, deleting, ios, nativePad).also {
                material = it
                original = view.background
                if (deleting) view.overlay.add(it) else {
                    // One UI can put the whole recoil disc in the foreground
                    // instead of the background. Keep unrelated foregrounds.
                    val front = view.foreground
                    if (front != null && front === view.field("mRecoilDrawable") &&
                        front.javaClass.name.endsWith(".SeslRecoilDrawable")) {
                        recoil = front
                        view.foreground = null
                    }
                    view.background = it
                }
            }
            if (ios && !deleting) glass.growth = if (nativePad) IosPin.GROWTH else growth
            glass.setBounds(0, 0, view.width, view.height)
            val down = view.isEnabled && (view.isPressed ||
                view.background?.state?.contains(android.R.attr.state_pressed) == true)
            val pulse = glass.consumeFlash()
            if (!ValueAnimator.areAnimatorsEnabled()) {
                pressed = down
                glass.illuminate(if (down) 1f else 0f)
                return
            }
            val phase = PinKeyFrames.phase(entering, pressed, down, pulse)
            if (phase == PinKeyFrames.Phase.KEEP) return
            if (phase == PinKeyFrames.Phase.PRESS || pulse) drop.stop()
            val continuePress = ios && pressed && !down && !deleting
            if (ios && down) {
                pressOrigin = pose
                downTimeMs = 0f
            }
            pressed = down
            val arriving = phase == PinKeyFrames.Phase.ARRIVE
            // The Samsung panel already owns the entrance when its animator
            // is running. Do not start a second set of ten animations.
            if (ios && arriving && nativeArrival) return
            val from = pose
            val length = when {
                ios && arriving -> IosPin.OPEN
                ios && down -> IosPin.DOWN
                ios -> IosPin.UP
                arriving -> PinKeyFrames.ARRIVE_MS
                down && !deleting -> PinKeyFrames.HOLD_MS
                down -> PinKeyFrames.PRESS_MS
                else -> PinKeyFrames.RELEASE_MS
            }
            if (!deleting) rate.request(view,length)
            val reach = if (nativePad && !deleting) IosPin.GROWTH else growth
            val origin = pressOrigin
            val elapsed = downTimeMs
            fun sample(t: Float) = if (ios && arriving) IosPin.entrance(row, column, t)
                else if (continuePress) IosPin.release(origin, elapsed, t, reach)
                // A whole re-tap may land between renders during rebound.
                // Run its full attack from the visible pose, even near peak.
                else if (ios && pulse && !down && !deleting) IosPin.release(from, 0f, t, reach)
                else if (ios) {
                    if (down) downTimeMs = t * IosPin.DOWN
                    IosPin.contact(from, down, t, reach)
                }
                else if (arriving) PinKeyFrames.entrance(t, nativeArrival)
                else if (down && !deleting) PinKeyFrames.sustain(from, t, false, topRow)
                else if (down) PinKeyFrames.contact(from, true, t, true)
                else PinReference.release(from, t, deleting)

            // Keep the glow responsive if a system animation owns this view.
            lightAnimation?.cancel()
            val native = view.animation?.takeIf { it !== motion && !it.hasEnded() }
            glass.localPress = !deleting && (nativePad || native != null)
            // Drive iOS lens and diameter on the same display frame. An
            // OEM animation retains priority and still gets the optical pulse.
            lightAnimation = if (ios && !nativePad && native == null) null else ValueAnimator.ofFloat(0f, 1f).apply {
                duration = length
                interpolator = LinearInterpolator()
                addUpdateListener {
                    if (material !== glass) return@addUpdateListener
                    val frame = sample(it.animatedFraction)
                    pose = frame
                    if (ios && !deleting) glass.lensScale(frame.scale)
                    glass.illuminate(frame.light)
                }
                start()
            }
            if (native != null || nativePad) return
            val tween = object : Animation() {
                override fun applyTransformation(time: Float, transform: Transformation) {
                    if (motion !== this) return
                    val frame = sample(time)
                    if (ios && material === glass) {
                        if (!deleting) glass.lensScale(frame.scale)
                        pose = frame
                        glass.illuminate(frame.light)
                    }
                    transform.matrix.setScale(frame.scale + frame.stretch, frame.scale - frame.stretch, view.width * .5f, view.height * .5f)
                    val diameter = minOf(view.width, view.height)
                    transform.matrix.postTranslate(frame.lateral * diameter, frame.shift * diameter)
                    transform.alpha = frame.alpha
                }
            }
            tween.interpolator = LinearInterpolator()
            tween.duration = length
            tween.fillAfter = down
            motion = tween
            view.startAnimation(tween)
        }

        fun clear() {
            rate.run()
            lightAnimation?.cancel()
            lightAnimation = null
            val own = motion
            motion = null
            if (own != null && view.animation === own) view.clearAnimation()
            material?.let {
                if (deleting) view.overlay.remove(it)
                else if (view.background === it) view.background = original
            }
            recoil?.let { if (view.foreground == null && view.field("mRecoilDrawable") === it) view.foreground = it }
            recoil = null
            material = null
            original = null
            pose = PinKeyFrames.rest
            pressOrigin = pose
            downTimeMs = 0f
            pressed = false
        }
    }
}
