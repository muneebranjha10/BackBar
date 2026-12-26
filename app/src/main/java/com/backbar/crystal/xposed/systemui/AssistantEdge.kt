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

/** Observe Android's completed Side-button dispatch. The native assistant
 * always runs synchronously, even if a visual is unsupported or cancelled. */
internal object AssistantEdge {
    // Resolve the host's own invocation-light panel. This SystemUI window
    // type is absent from the public SDK. If unavailable, keep stock behavior.
    private val navigationPanel by lazy {
        runCatching { LayoutParams::class.java.getField("TYPE_NAVIGATION_BAR_PANEL").getInt(null) }
            .getOrNull()?.takeIf { it == LayoutParams.FIRST_SYSTEM_WINDOW + 24 }
    }
    private val main = Handler(Looper.getMainLooper())
    private var active: Pending? = null
    private var warm = false

    fun install(): Int {
        val manager = HookEnv.findClass("com.android.systemui.assist.AssistManager") ?: return 0
        // Some builds implement only one overload, others call one from
        // inside the other. The first queued effect owns the visible window.
        DozeTracker.addListener(::refresh)
        return manager.hookAllAfter("startAssist") { chain, _ ->
            val request = chain.args.lastOrNull() as? Bundle ?: return@hookAllAfter
            val kind = request.getInt("invocation_type", -1)
            if (kind != AssistantMotion.POWER) return@hookAllAfter
            val host = chain.args.firstOrNull() as? Context
                ?: chain.thisObject.field("mContext") as? Context ?: return@hookAllAfter
            val at = SystemClock.uptimeMillis()
            main.post {
                Guard.run("AssistantEdge.start", Unit) {
                    if (enabled() && active == null && AssistantMotion.fresh(at,SystemClock.uptimeMillis()))
                        show(host,kind)
                }
            }
        }
    }

    private fun show(context: Context, kind: Int) {
        val display = if (context.isUiContext) context.display else
            context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display == null || !AssistantMotion.eligible(kind,awake(context),locked(context),
                display.displayId,ValueAnimator.areAnimatorsEnabled())) return
        val panel = navigationPanel ?: return
        val user = currentUser() ?: return
        val window = context.createWindowContext(display,panel,null)
        val wm = window.getSystemService(WindowManager::class.java) ?: return
        val view = AssistantLightView(window,warm,SystemClock.uptimeMillis())
        val pending = Pending(user,view,wm,panel)
        if (pending.start()) warm = !warm
    }

    private fun currentUser() = ActivityManager::class.java.callStatic("getCurrentUser") as? Int
    private fun enabled() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.ASSISTANT_LIGHT,false) &&
        !ModulePrefs.boolean(PrefKeys.BIXBY_GLASS, false)
    private fun awake(c: Context) = c.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        !DozeTracker.isDozing
    private fun locked(c: Context) = c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false

    fun refresh() {
        main.post {
            active?.let { if (!enabled() || !it.visible()) it.finish() }
        }
    }

    private class Pending(val user: Int, val view: AssistantLightView, val wm: WindowManager, val panel: Int) {
        fun visible() = AssistantMotion.current(view.started,SystemClock.uptimeMillis(),
            currentUser() == user,awake(view.context),locked(view.context))
        private val done = Runnable { finish() }
        private val stop = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { finish() }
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
                view.failed = { finish() }
                view.context.registerReceiver(stop, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction("android.intent.action.USER_SWITCHED")
                }, Context.RECEIVER_NOT_EXPORTED)
                wm.addView(view,lp)
                check(main.postAtTime(done,view.started + AssistantMotion.DURATION))
                true
            } catch (failure: Throwable) {
                finish()
                Guard.fail("AssistantEdge.window",failure)
                false
            }
        }

        fun finish() {
            if (active !== this) return
            active = null
            main.removeCallbacks(done)
            view.failed = null
            runCatching { view.context.unregisterReceiver(stop) }
            runCatching { wm.removeViewImmediate(view) }.onFailure { runCatching { wm.removeView(view) } }
        }
    }
}
