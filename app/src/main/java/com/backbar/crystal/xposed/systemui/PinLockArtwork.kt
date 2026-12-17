package com.backbar.crystal.xposed.systemui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.intercept
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Only the two passive pieces of lock-screen artwork. No changes to
 * enrollment, sensor targets, prompt, AOD, authentication or accessibility. */
internal object PinLockArtwork : View.OnAttachStateChangeListener {
    private const val HOST = "com.android.systemui.biometrics.UdfpsKeyguardView"
    private val hosts = WeakHashMap<ViewGroup, Boolean>()
    private val watches = WeakHashMap<ViewGroup, Watch>()
    private val hidden = WeakHashMap<View, Float>()
    private var active = WeakReference<ViewGroup>(null)
    private var container = 0
    private var icons = intArrayOf()

    private class Watch(group: ViewGroup) : ViewTreeObserver.OnPreDrawListener {
        private val host = WeakReference(group)
        override fun onPreDraw(): Boolean {
            runCatching { host.get()?.let(::paint) }
            return true
        }
    }

    fun install(): Int = HookEnv.findClass(HOST)?.declaredConstructors?.count { ctor ->
        ctor.intercept { chain ->
            val result = chain.proceed()
            val root = chain.thisObject as? ViewGroup
            if (root != null && root.javaClass.name == HOST) runCatching {
                // Inflation may take place on a worker thread.
                if (Looper.myLooper() == Looper.getMainLooper()) register(root)
                else root.post { runCatching { register(root) } }
            }
            result
        } != null
    } ?: 0

    private fun register(group: ViewGroup) {
        if (hosts.put(group, true) == null) group.addOnAttachStateChangeListener(this)
        if (active.get() != null && group.isAttachedToWindow) watch(group)
    }

    fun showPanel(panel: ViewGroup) {
        if (active.get() === panel) return
        clear()
        active = WeakReference(panel)
        container = PinPanelFit.systemId(panel, "udfps_animation_view_internal")
        icons = intArrayOf(PinPanelFit.systemId(panel, "udfps_lockscreen_fp"),
            PinPanelFit.systemId(panel, "udfps_keyguard_fp_bg"))
        if (container == 0) return
        (panel.rootView as? ViewGroup)?.let(::watch)
        for (host in hosts.keys.toList()) if (host.isAttachedToWindow) watch(host)
    }

    private fun watch(root: ViewGroup) {
        if (root.display?.displayId != 0 || watches.containsKey(root)) return
        val listener = Watch(root)
        root.viewTreeObserver.addOnPreDrawListener(listener)
        watches[root] = listener
        paint(root)
    }

    private fun paint(root: ViewGroup) {
        val panel = active.get() ?: return
        if (container == 0 || !panel.isShown || panel.windowVisibility != View.VISIBLE ||
            panel.alpha <= 0f || DozeTracker.isDozing || !GlassConfig.pinKeyMotion) {
            restore()
            return
        }
        val group = root.findViewById<View>(container) as? ViewGroup ?: return
        for (id in icons) {
            if (id == 0) continue
            val icon = group.findViewById<View>(id) ?: continue
            if (icon.parent !== group || !icon.isShown || icon.isClickable || icon.isLongClickable ||
                icon.isFocusable || icon.isActivated || icon.isAccessibilityFocused) {
                undo(icon)
                continue
            }
            // A separate transition multiplier leaves the platform's current
            // animation opacity intact when the panel goes away.
            if (icon.transitionAlpha > 0f) {
                hidden[icon] = icon.transitionAlpha
                icon.transitionAlpha = 0f
            }
        }
    }

    private fun undo(v: View) {
        val original = hidden.remove(v) ?: return
        if (v.transitionAlpha == 0f) v.transitionAlpha = original
    }

    private fun restore() {
        hidden.keys.toList().forEach { runCatching { undo(it) } }
    }

    private fun remove(root: ViewGroup) {
        val listener = watches.remove(root) ?: return
        root.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
    }

    fun clear() {
        active.clear()
        watches.keys.toList().forEach { runCatching { remove(it) } }
        restore()
    }

    override fun onViewAttachedToWindow(v: View) {
        if (v is ViewGroup && active.get() != null) runCatching { watch(v) }
    }

    override fun onViewDetachedFromWindow(v: View) {
        if (v is ViewGroup) runCatching { remove(v) }
        restore()
    }
}
