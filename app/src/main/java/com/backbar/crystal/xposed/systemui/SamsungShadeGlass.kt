package com.backbar.crystal.xposed.systemui

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.hook.setField
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Samsung-specific adapter for GlassLayer's shade tint/blur settings.
 * Verified against the supplied SystemUI DEX: SecQpBlurController.doBlur(float, BlurType)
 * delegates to SecPanelWindowBlurBinder.doBlur(BlurType), which calls
 * SecPanelWindowBlurInteractor.getSemBlurInfoBuilder(int radius).
 * SecPanelBackground.setAlpha(float) multiplies the input by mMaxAlpha
 * and stores the original input in mCurrentAlpha.
 *
 * No screenshots, no new blur windows, no QpRune changes. Only modify the
 * OEM's existing QUICK_PANEL blur when unlocked, never force a blocked blur.
 */
internal object SamsungShadeGlass {
    private const val TAG = "LiquidBarShade"
    private const val CONTROLLER = "com.android.systemui.blur.SecQpBlurController"
    private const val BINDER = "com.android.systemui.blur.ui.viewbinder.SecPanelWindowBlurBinder"
    private const val INTERACTOR = "com.android.systemui.blur.domain.interactor.SecPanelWindowBlurInteractor"
    private const val BACKGROUND = "com.android.systemui.statusbar.phone.SecPanelBackground"
    private const val TYPE = "com.android.systemui.blur.di.SecPanelBlurBinding\$BlurType"
    private val main = Handler(Looper.getMainLooper())
    private val inQuickBlur = ThreadLocal<Boolean>()
    private val rawAlpha = WeakHashMap<View, Float>()
    private val changedViews = WeakHashMap<View, Boolean>()
    private var controller: WeakReference<Any>? = null
    private var lastStatus = ""
    private var lastConfig = ""
    private var firstRadius = false
    private var firstAlpha = false
    var installed = false
        private set

    fun install(): Int {
        val ct = HookEnv.findClass(CONTROLLER) ?: return 0
        val bt = HookEnv.findClass(BINDER) ?: return 0
        val it = HookEnv.findClass(INTERACTOR) ?: return 0
        val bg = HookEnv.findClass(BACKGROUND) ?: return 0
        val controllerDraw = ct.findMethod("doBlur") {
            it.parameterTypes.size == 2 && it.parameterTypes[0] == Float::class.javaPrimitiveType &&
                it.parameterTypes[1].name == TYPE
        } ?: return 0
        val bindDraw = bt.findMethod("doBlur") {
            it.parameterTypes.size == 1 && it.parameterTypes[0].name == TYPE
        } ?: return 0
        val radius = it.findMethod("getSemBlurInfoBuilder") {
            it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) &&
                it.returnType.name == "android.view.SemBlurInfo\$Builder"
        } ?: return 0
        val alpha = bg.findMethod("setAlpha") {
            it.declaringClass == bg && it.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType))
        } ?: return 0
        val handles = ArrayList<io.github.libxposed.api.XposedInterface.HookHandle>()
        fun remember(handle: io.github.libxposed.api.XposedInterface.HookHandle?) {
            if (handle != null) handles.add(handle)
        }
        remember(controllerDraw.intercept { chain ->
            if ((chain.args.getOrNull(1) as? Enum<*>)?.name == "QUICK_PANEL") {
                chain.thisObject?.let { controller = WeakReference(it) }
            }
            chain.proceed()
        })
        remember(bindDraw.intercept { chain ->
            val old = inQuickBlur.get()
            inQuickBlur.set((chain.args.firstOrNull() as? Enum<*>)?.name == "QUICK_PANEL")
            try { chain.proceed() }
            finally { if (old == null) inQuickBlur.remove() else inQuickBlur.set(old) }
        })
        remember(radius.intercept { chain ->
            if (!installed || inQuickBlur.get() != true) return@intercept chain.proceed()
            val stock = chain.args.firstOrNull() as? Int ?: return@intercept chain.proceed()
            if (stock <= 0 || !canStyle() || blocked(chain.thisObject)) return@intercept chain.proceed()
            val adjusted = (stock * GlassConfig.backgroundBlur.coerceIn(0f,1f)).roundToInt().coerceIn(0,stock)
            if (!firstRadius) {
                firstRadius = true
                Log.i(TAG, "QUICK_PANEL native blur radius: $stock -> $adjusted")
            }
            chain.proceedWithArgs { it[0] = adjusted }
        })
        remember(alpha.intercept { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            if (Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
            val stock = chain.args.firstOrNull() as? Float ?: return@intercept chain.proceed()
            if (!stock.isFinite() || stock !in 0f..1f) return@intercept chain.proceed()
            rawAlpha[view] = stock
            val multiplier = if (installed && canStyle()) tintMultiplier() else 1f
            if (stock <= 0f || multiplier == 1f) {
                changedViews.remove(view)
                return@intercept chain.proceed()
            }
            val adjusted = (stock * multiplier).coerceIn(0f,1f)
            val result = chain.proceedWithArgs { it[0] = adjusted }
            // Keep the OEM expansion state unmodified; only presentation changes.
            view.setField("mCurrentAlpha", stock)
            changedViews[view] = true
            if (!firstAlpha) {
                firstAlpha = true
                Log.i(TAG, "Samsung panel tint alpha: $stock -> $adjusted")
            }
            result
        })
        // Partial installs remain inert, even if a hook failed. Generic shade
        // implementation is available as fallback on unsupported builds.
        installed = handles.size == 4
        Log.i(TAG, "Samsung shade adapter hooks=${handles.size}/4; installed=$installed")
        HookEnv.log("SamsungShadeGlass hooks=${handles.size}/4; installed=$installed")
        if (installed) refresh()
        return if (installed) handles.size else 0
    }

    private fun canStyle(): Boolean {
        return GlassConfig.shadeBackgroundActive && isUnlockedShade()
    }

    private fun isUnlockedShade(): Boolean {
        if (DozeTracker.isDozing) return false
        val c = controller?.get()
        val state = c?.call("getStatusBarState\$2") as? Int
        // State 0 is unlocked SHADE. Preserve stock in keyguard, bouncer, doze,
        // unknown states and on devices where the verified state accessor fails.
        val valid = state == 0
        val reason = if (valid) "unlocked shade" else "stock: statusBarState=$state"
        if (lastStatus != reason) { lastStatus = reason; Log.i(TAG,reason) }
        return valid
    }

    private fun blocked(interactor: Any?): Boolean =
        interactor?.field("shouldBlockWindowBlur").call("getValue") != false

    private fun tintMultiplier(): Float {
        val c = controller?.get() ?: return 1f
        val settings = c.field("settingsInteractor")
        val reduced = settings.field("blurReduced").call("getValue") != false
        val battery = settings.field("minimalBatteryUse").call("getValue") == true
        val vendorInteractor = c.field("panelBlurBinding").field("secPanelWindowBlurInteractor")
        // If native blur isn't positively available, preserve the OEM opacity.
        // Never expose the background just because a blur hook is missing.
        if (reduced || battery || !WindowBlurState.enabled || blocked(vendorInteractor)) return 1f
        return GlassConfig.backgroundDim.coerceIn(0f,1f)
    }

    fun refresh() {
        main.post {
            val config = "enabled=${GlassConfig.shadeBackgroundActive}, dim=${GlassConfig.backgroundDim}, blur=${GlassConfig.backgroundBlur}, windowBlur=${WindowBlurState.enabled}"
            if (lastConfig == config) return@post
            lastConfig = config
            firstRadius = false
            firstAlpha = false
            Log.i(TAG, config)
            // Restore/refresh only views previously modified, plus attached views
            // while unlocked. Do not replay old panel expansion on the lockscreen.
            if (isUnlockedShade()) {
                rawAlpha.entries.toList().forEach { (view, stock) ->
                    if (!view.isAttachedToWindow || view.field("mCurrentAlpha") != stock) return@forEach
                    runCatching { view.alpha = stock }
                }
            }
            // The OEM radius is recalculated by the normal next panel expansion.
            // Avoid forcing an OEM animation or resetting its private cache.
        }
    }
}
