package com.backbar.crystal.xposed.systemui

import java.lang.ref.WeakReference
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.*
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.*
import com.backbar.crystal.xposed.hook.hookAllBefore
import android.view.MotionEvent
import android.view.Display
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import com.backbar.crystal.charging.*
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.HostApplication

/** Receive physical power changes once per SystemUI process. Never wake or unlock a device. */
internal object EclipseCharging {
    private val main = Handler(Looper.getMainLooper())
    private val plug = PlugEvents()
    private var activeRef: WeakReference<EclipseView>? = null
    private val active get() = activeRef?.get()
    private val pending = EclipseStart()
    private val wakeRetry = Runnable {
        runCatching { HostApplication.get()?.let { show(it, waking = true) } }
            .onFailure { cancel(); HookEnv.log("Eclipse wake retry failed", it) }
    }
    private var level: Int? = null
    private var registered = false
    private val enabled get() = GlassConfig.enabled && GlassConfig.chargingRipple

    fun install(): Int {
        main.post { register(10) }
        // Observe the first keyguard touch without consuming or redirecting it.
        return 1 + HookEnv.findClass("com.android.systemui.shade.NotificationShadeWindowView")
            .hookAllBefore("dispatchTouchEvent") { chain ->
                if (active != null && (chain.args.firstOrNull() as? MotionEvent)?.actionMasked == MotionEvent.ACTION_DOWN)
                    cancel()
            }
    }

    private fun register(retries: Int) {
        if (registered) return
        val app = HostApplication.get()
        if (app == null) {
            if (retries > 0) main.postDelayed({ register(retries-1) }, 500)
            return
        }
        runCatching {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction("android.intent.action.USER_SWITCHED")
            }
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            registered = true
        }.onFailure { HookEnv.log("Eclipse registration failed",it) }
    }

    fun refresh() { main.post { if (!enabled) cancel() } }
    private fun clearPending() {
        pending.clear()
        main.removeCallbacks(wakeRetry)
    }

    private fun cancel() {
        clearPending()
        active?.stop()
    }

    private fun recheck() {
        main.removeCallbacks(wakeRetry)
        main.postDelayed(wakeRetry, EclipseStart.RETRY_MS)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            runCatching {
                when (intent.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        level = EclipseMotion.level(intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),
                            intent.getIntExtra(BatteryManager.EXTRA_SCALE,100))
                        val powered = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) > 0
                        val start = plug.connected(powered)
                        if (!powered) cancel()
                        else if (enabled) {
                            if (start) pending.request(SystemClock.elapsedRealtime())
                            show(context, waking = false)
                        }
                    }
                    Intent.ACTION_SCREEN_ON -> show(context, waking = true)
                    Intent.ACTION_POWER_DISCONNECTED -> { plug.connected(false); cancel() }
                    else -> cancel()
                }
            }.onFailure { cancel(); HookEnv.log("Eclipse connection failed", it) }
        }
    }

    private fun show(context: Context, waking: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!pending.isLive(now)) { clearPending(); return }
        if (!enabled || active != null || !ValueAnimator.areAnimatorsEnabled()) {
            clearPending()
            return
        }
        val interactive = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        if (interactive && context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) {
            clearPending() // Do not start later after an unlocked insertion.
            return
        }
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        val percent = level ?: context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        when (pending.screen(now, interactive, display?.state == Display.STATE_ON, percent != null, waking)) {
            EclipseStart.Route.WAIT -> return // no polling while asleep
            EclipseStart.Route.RETRY -> { recheck(); return }
            EclipseStart.Route.STOP -> { clearPending(); return }
            EclipseStart.Route.PLAY -> Unit
        }
        val target = display ?: return
        val battery = percent ?: return
        clearPending() // one overlay per hardware insertion
        val panel = LayoutParams::class.java.getField("TYPE_NAVIGATION_BAR_PANEL").getInt(null)
        val window = context.createWindowContext(target,panel,null)
        val wm = window.getSystemService(WindowManager::class.java) ?: return
        val bounds = wm.currentWindowMetrics.bounds
        if (bounds.width() >= bounds.height()) return
        val assets = context.createPackageContext(HookEnv.module.moduleApplicationInfo.packageName,0).assets
        val lp = LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT,panel,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply {
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "LiquidBar Eclipse"
        }
        lateinit var clip: EclipseView
        var added = false
        clip = EclipseView(window,assets,battery) {
            if (active === clip) activeRef = null
            // addView registers before the first attachment traversal.
            // A disconnect in that interval must still remove the overlay.
            if (added) {
                added = false
                runCatching { wm.removeViewImmediate(clip) }
            }
        }
        activeRef = WeakReference(clip)
        wm.addView(clip,lp)
        added = true
    }
}
