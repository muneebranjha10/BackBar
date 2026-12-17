package com.backbar.crystal.xposed.systemui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.intercept
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Only passive lock-screen imagery in verified keyguard hosts. No changes to
 * enrollment, sensor targets, prompt, AOD, authentication or accessibility. */
internal object PinLockArtwork : View.OnAttachStateChangeListener {
    private const val HOST = "com.android.systemui.biometrics.UdfpsKeyguardView"
    private const val ENTRY = "com.android.systemui.keyguard.ui.view.DeviceEntryIconView"
    private var entryId = 0
    private var fgId = 0
    private var bgId = 0
    private val pos = IntArray(2)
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

    fun install(): Int = listOf(HOST, ENTRY).sumOf { type -> installHost(type) }

    private fun installHost(type: String): Int = HookEnv.findClass(type)?.declaredConstructors?.count { ctor ->
        ctor.intercept { chain ->
            val result = chain.proceed()
            val root = chain.thisObject as? ViewGroup
            if (root != null && root.javaClass.name == type) runCatching {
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
        entryId = PinPanelFit.systemId(panel, "device_entry_icon_view")
        fgId = PinPanelFit.systemId(panel, "device_entry_icon_fg")
        bgId = PinPanelFit.systemId(panel, "device_entry_icon_bg")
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
        if (!panel.isAttachedToWindow || !panel.isShown || panel.windowVisibility != View.VISIBLE ||
            panel.alpha <= 0f || DozeTracker.isDozing || !GlassConfig.pinKeyMotion) {
            restore()
            return
        }
        // One UI can construct the newer entry icon in code. Only its
        // lower-screen ImageViews are decorative. Leave its input sibling,
        // accessibility and the status/lock icon at the top untouched.
        val entry = when {
            root.javaClass.name == ENTRY -> root
            entryId != 0 -> root.findViewById<View>(entryId) as? ViewGroup
            else -> null
        }
        if (entry != null && entry.javaClass.name == ENTRY) {
            val fg = image(entry, fgId, "iconView")
            val bg = image(entry, bgId, "bgView")
            entry.getLocationOnScreen(pos)
            val center = pos[1] + entry.height / 2
            panel.rootView.getLocationOnScreen(pos)
            val height = panel.rootView.height
            val lower = PinLegibility.lowerIcon(center - pos[1], entry.height, height)
            for (icon in listOfNotNull(fg, bg)) {
                if (lower) conceal(icon) else undo(icon)
            }
        }
        if (container == 0) return
        val group = root.findViewById<View>(container) as? ViewGroup ?: return
        for (id in icons) {
            if (id == 0) continue
            val icon = group.findViewById<View>(id) ?: continue
            if (icon.parent === group) conceal(icon)
        }
    }

    private fun image(group: ViewGroup, id: Int, field: String): ImageView? {
        val v = if (id != 0) group.findViewById<View>(id) as? ImageView else null
        return (v ?: group.field(field) as? ImageView)?.takeIf { it.parent === group }
    }

    private fun conceal(icon: View) {
        if (!icon.isShown || icon.isClickable || icon.isLongClickable || icon.isFocusable ||
            icon.isActivated || icon.isAccessibilityFocused) {
            undo(icon)
            return
        }
        if (icon.transitionAlpha > 0f) {
            hidden[icon] = icon.transitionAlpha
            icon.transitionAlpha = 0f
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
