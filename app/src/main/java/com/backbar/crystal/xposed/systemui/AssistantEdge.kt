package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import com.backbar.crystal.assistant.AssistantLightView
import com.backbar.crystal.assistant.AssistantMotion
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.reflect.Method

/** Wait only at the assistant entry point, after the OS has classified the gesture.
 * Do not listen to key events, select an app or retain an Xposed chain. */
internal object AssistantEdge {
    // Resolve the host's own invocation-light panel. This SystemUI window
    // type is absent from the public SDK. If unavailable, keep stock behavior.
    private val navigationPanel by lazy {
        runCatching { LayoutParams::class.java.getField("TYPE_NAVIGATION_BAR_PANEL").getInt(null) }
            .getOrNull()?.takeIf { it == LayoutParams.FIRST_SYSTEM_WINDOW + 24 }
    }
    private val main = Handler(Looper.getMainLooper())
    private var active: Pending? = null
    private var forwarding = false
    private var warm = false

    fun install(): Int {
        val manager = HookEnv.findClass("com.android.systemui.assist.AssistManager") ?: return 0
        // Samsung's one-argument method delegates to the context overload.
        val target = manager.findMethod("startAssist") {
            it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(Context::class.java,Bundle::class.java))
        } ?: manager.findMethod("startAssist") {
            it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(Bundle::class.java))
        } ?: return 0
        target.intercept { chain ->
            if (Looper.myLooper() != Looper.getMainLooper() || forwarding || !enabled())
                return@intercept chain.proceed()
            val delayed = Guard.run("AssistantEdge.start", false) {
                val managerInstance = chain.thisObject ?: return@run false
                val args = chain.args.toTypedArray<Any?>()
                val request = args.lastOrNull() as? Bundle ?: return@run false
                val context = (args.firstOrNull() as? Context ?: managerInstance.field("mContext") as? Context)
                    ?: return@run false
                val kind = request.getInt("invocation_type", -1)
                if (kind != AssistantMotion.POWER) {
                    active?.finish(false)
                    return@run false
                }
                val display = if (context.isUiContext) context.display else
                    context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                if (display == null || !AssistantMotion.eligible(kind, awake(context), locked(context),
                        display.displayId, ValueAnimator.areAnimatorsEnabled())) return@run false
                val user = currentUser() ?: return@run false
                if (active != null) {
                    // Coalesce another recognized invocation into a single immediate launch.
                    active?.finish(false)
                    return@run false
                }
                args[args.lastIndex] = Bundle(request)
                val panel = navigationPanel ?: return@run false
                val window = context.createWindowContext(display, panel, null)
                val wm = window.getSystemService(WindowManager::class.java) ?: return@run false
                val view = AssistantLightView(window,warm,SystemClock.uptimeMillis())
                val pending = Pending(target,managerInstance,args,user,view,wm,panel)
                if (!pending.start()) return@run false
                warm = !warm
                true
            }
            if (delayed) null else chain.proceed()
        } ?: return 0
        return 1
    }

    private fun currentUser() = ActivityManager::class.java.callStatic("getCurrentUser") as? Int
    private fun enabled() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.ASSISTANT_LIGHT,false) &&
        !ModulePrefs.boolean(PrefKeys.BIXBY_GLASS, false)
    private fun awake(c: Context) = c.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        !DozeTracker.isDozing
    private fun locked(c: Context) = c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false

    fun refresh() {
        // Turning off only the animation must not swallow the user's
        // already-issued native assistant request. finish still checks
        // current user, age, unlocked state and screen visibility.
        main.post { if (!enabled()) active?.finish(true) }
    }

    private class Pending(val target: Method, val owner: Any, val args: Array<Any?>, val user: Int,
                          val view: AssistantLightView, val wm: WindowManager, val panel: Int) {
        private val done = Runnable { finish(true) }
        private val stop = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { finish(false) }
        }
        fun start(): Boolean {
            val lp = LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT,panel,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT).apply {
                setFitInsetsTypes(0)
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                title = "LiquidBar assistant light"
            }
            active = this
            return try {
                view.failed = { finish(true) }
                view.context.registerReceiver(stop, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction("android.intent.action.USER_SWITCHED")
                }, Context.RECEIVER_NOT_EXPORTED)
                wm.addView(view,lp)
                check(main.postAtTime(done,view.started + AssistantMotion.DURATION))
                true
            } catch (failure: Throwable) {
                finish(false)
                Guard.fail("AssistantEdge.window",failure)
                false
            }
        }

        fun finish(launch: Boolean) {
            if (active !== this) return
            active = null
            main.removeCallbacks(done)
            view.failed = null
            runCatching { view.context.unregisterReceiver(stop) }
            runCatching { wm.removeViewImmediate(view) }.onFailure { runCatching { wm.removeView(view) } }
            if (!launch) return
            Guard.run("AssistantEdge.forward", Unit) {
                if (!AssistantMotion.current(view.started,SystemClock.uptimeMillis(),currentUser() == user,
                        awake(view.context),locked(view.context))) return@run
                forwarding = true
                try { target.invoke(owner,*args) } finally { forwarding = false }
                Unit
            }
        }
    }
}
