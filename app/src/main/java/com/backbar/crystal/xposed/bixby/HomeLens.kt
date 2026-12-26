package com.backbar.crystal.xposed.bixby

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.os.Bundle
import android.view.WindowManager
import com.backbar.crystal.xposed.hook.HostApplication
import com.backbar.crystal.xposed.hook.wallpaperTexture
import java.util.concurrent.Executors
import android.app.BroadcastOptions
import android.content.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.assistant.BixbyRefraction
import com.backbar.crystal.assistant.BixbyMotion
import com.backbar.crystal.assistant.Stage
import com.backbar.crystal.data.source.ReportContract
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.launcher.FluidUnlock
import com.backbar.crystal.xposed.prefs.ModulePrefs

/** Short, sender-verified optical leases. Only send the public shell geometry. */
internal object HomeLens {
    private const val ACTION = "com.backbar.crystal.action.BIXBY_LENS_V2"
    private const val DISMISSED = "com.backbar.crystal.action.CENTER_DISMISSED"
    private const val HOME = "com.sec.android.app.launcher"
    private const val EXPIRY = 2250L
    private var current: Binding? = null
    private val worker by lazy {
        Executors.newSingleThreadExecutor { task ->
            Thread(task,"HomeGlassPhoto").apply { isDaemon = true }
        }
    }

    // SystemUI sends only a timestamp after removing the center window.
    fun centerDismissed(context: Context) {
        val intent = Intent(DISMISSED).setPackage(HOME)
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra("at", SystemClock.uptimeMillis())
        val opts = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
        context.sendOrderedBroadcast(intent,null,opts,null,null,0,null,null)
    }

    fun send(context: Context, stage: Stage, now: Long, top: Int = 0,
             height: Float = .52f, cardTop: Int = 0, width: Float = .94f, detached: Boolean = false,
             cancel: Boolean = false, centerX: Int = 0, unit: Int = 0, openedAt: Long = now,
             bar: IntArray? = null) {
        runCatching {
            val intent = Intent(ACTION).setPackage(HOME)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("openedAt",openedAt).putExtra("stage",stage.name).putExtra("at",now).putExtra("top",top)
                .putExtra("centerX",centerX).putExtra("unit",unit)
                .putExtra("width",width).putExtra("detached",detached).putExtra("cancel",cancel)
                .putExtra("height",height).putExtra("cardTop",cardTop)
            if (bar != null) intent.putExtra("followUp",bar)
            val opts = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
            context.sendOrderedBroadcast(intent,null,opts,null,null,0,null,null)
        }
    }

    private fun started(activity: Activity) {
        if (activity.packageName != HOME || activity.isFinishing || activity.isDestroyed ||
            activity.display?.displayId != 0 || current?.activity === activity) return
        val isHome = activity.intent?.hasCategory(Intent.CATEGORY_HOME) == true ||
            activity.javaClass.simpleName in setOf("Launcher","LauncherActivity") ||
            HookEnv.findClass("com.sec.android.app.launcher.Launcher")?.isInstance(activity) == true
        if (!isHome) return
        runCatching {
            current?.close()
            current = Binding(activity).also { it.register() }
        }.onFailure { HookEnv.log("Home lens registration failed",it) }
    }
    private fun stopped(activity: Activity) {
        current?.takeIf { it.activity === activity }?.close()
    }
    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = started(activity)
        override fun onActivityResumed(activity: Activity) = started(activity)
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = stopped(activity)
        override fun onActivityDestroyed(activity: Activity) = stopped(activity)
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    }

    fun install() {
        // One UI variants inherit onStart. The application callback also
        // covers those builds and launcher subclasses with different names.
        val main = Handler(Looper.getMainLooper())
        main.post(object : Runnable {
            private var attempts = 0
            override fun run() {
                val app = HostApplication.get()
                if (app == null) {
                    if (++attempts < 16) main.postDelayed(this,125L)
                    return
                }
                if (app.packageName == HOME) app.registerActivityLifecycleCallbacks(lifecycle)
            }
        })
        val launcher = HookEnv.findClass("com.sec.android.app.launcher.Launcher")
        for (name in listOf("onStart","onResume")) {
            launcher.hookAllAfter(name) { chain,_ -> (chain.thisObject as? Activity)?.let(::started) }
        }
        for (name in listOf("onStop","onDestroy")) {
            launcher.hookAllAfter(name) { chain,_ -> (chain.thisObject as? Activity)?.let(::stopped) }
        }
        ModulePrefs.addListener { main.post { if (!BixbyGlass.enabled()) current?.reset() } }
    }

    private class Binding(val activity: Activity) : BroadcastReceiver() {
        private var lens: BixbyRefraction? = null
        private val main = Handler(Looper.getMainLooper())
        private val expire = Runnable { reset() }
        private var last = -1L
        private var lastDismiss = -1L

        // Window focus may return a few frames after SystemUI removes the panel.
        private fun revealWhenReady(at: Long) {
            if (current !== this || at != lastDismiss || SystemClock.uptimeMillis()-at !in 0L..700L ||
                !eligible() || keyguard?.isDeviceLocked != false) return
            val root = activity.window.decorView
            if (!root.isAttachedToWindow || root.display?.displayId != 0) return
            if (!root.hasWindowFocus()) {
                main.postDelayed({ revealWhenReady(at) },16L)
                return
            }
            FluidUnlock.onCenterDismissed(root)
        }
        private var photoEpoch = 0L
        private val keyguard = activity.getSystemService(KeyguardManager::class.java)
        private fun eligible() = activity.window.decorView.isShown &&
            activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0 &&
            keyguard?.isKeyguardLocked == false && !activity.isFinishing && !activity.isDestroyed

        private fun loadPhoto(target: BixbyRefraction) {
            val token = ++photoEpoch
            val app = activity.applicationContext
            worker.execute {
                val photo = runCatching {
                    val manager = WallpaperManager.getInstance(app)
                    val home = WallpaperManager.FLAG_SYSTEM
                    val id = manager.getWallpaperId(home)
                    manager.wallpaperTexture(home)?.takeIf { manager.getWallpaperId(home) == id }
                }.getOrNull() ?: return@execute
                main.post {
                    if (token == photoEpoch && this === current && lens === target && eligible())
                        target.wallpaper(photo)
                }
            }
        }
        fun register() {
            activity.registerReceiver(this,IntentFilter(ACTION).apply {
                addAction(DISMISSED)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
            },Context.RECEIVER_EXPORTED)
        }
        override fun onReceive(context: Context, intent: Intent) {
            if (this !== current) return
            if (intent.action == DISMISSED) {
                runCatching {
                    val sender = ReportContract.SYSTEMUI_PACKAGE
                    if (sentFromPackage != sender || sentFromUid != activity.packageManager.getPackageUid(sender,0)) return
                    val at = intent.getLongExtra("at",-1L)
                    if (at <= lastDismiss || SystemClock.uptimeMillis()-at !in 0L..700L) return
                    lastDismiss = at
                    revealWhenReady(at)
                }.onFailure { HookEnv.log("Home reveal failed",it) }
                return
            }
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                val root = activity.window.decorView
                root.postOnAnimation {
                    if (current === this && eligible()) FluidUnlock.onHomeUnlocked(root)
                }
                return
            }
            if (intent.action == Intent.ACTION_SCREEN_OFF || intent.action == Intent.ACTION_WALLPAPER_CHANGED) {
                lastDismiss = SystemClock.uptimeMillis()
                reset()
                return
            }
            if (intent.action != ACTION) return
            runCatching {
                if (sentFromPackage != ReportContract.BIXBY ||
                    sentFromUid != activity.packageManager.getPackageUid(ReportContract.BIXBY,0)) return
                val at = intent.getLongExtra("at",-1L)
                if (at < last || SystemClock.uptimeMillis()-at !in 0L..EXPIRY) return
                last = at
                if (!BixbyGlass.enabled() || !eligible() || intent.getBooleanExtra("cancel",false)) return reset()
                val stage = Stage.entries.firstOrNull { it.name == intent.getStringExtra("stage") } ?: return reset()
                val on = stage != Stage.CLOSED
                val joining = on && lens == null
                if (joining) {
                    val content = activity.findViewById<View>(android.R.id.content) ?: return
                    lens = BixbyRefraction(content).also { loadPhoto(it) }
                }
                val top = intent.getIntExtra("top",0).coerceIn(0,activity.window.decorView.width/4)
                val height = intent.getFloatExtra("height",.52f)
                if (!height.isFinite() || height !in .29f..1.12f) return reset()
                val cardTop = intent.getIntExtra("cardTop",0).coerceIn(0,activity.window.decorView.width/4)
                val width = intent.getFloatExtra("width",.94f)
                if (!width.isFinite() || width !in .94f..3.2f) return reset()
                val decor = activity.window.decorView
                val short = BixbyMotion.unit(decor.width,decor.height)
                val centerX = intent.getIntExtra("centerX",0)
                val unit = intent.getIntExtra("unit",0)
                if (on && (centerX !in 1 until decor.width || unit !in (short*2/3)..(short*11/10))) return reset()
                val origin = intent.getLongExtra("openedAt",at)
                val syncTime = if (joining && stage.isOrb && at-origin in 0L..EXPIRY) origin else at
                lens?.show(stage,syncTime,top,height,cardTop,width,intent.getBooleanExtra("detached",false),
                    centerX,unit)
                val bar = intent.getIntArrayExtra("followUp")?.takeIf { b ->
                    stage == Stage.ANSWER && b.size == 4 && b[0] in 1..decor.height &&
                        b[1] in 1..decor.width && b[2] in 1..short/3 && b[3] in 1..short/5
                }
                lens?.followUp(bar)
                main.removeCallbacks(expire)
                main.postDelayed(expire,if (on) EXPIRY else BixbyMotion.MAX_CLOSE+80L)
            }.onFailure { HookEnv.log("Home optics failed",it); reset() }
        }
        fun reset() {
            photoEpoch++
            main.removeCallbacks(expire)
            lens?.clear()
            lens = null
        }
        fun close() {
            reset()
            if (current === this) current = null
            runCatching { activity.unregisterReceiver(this) }
        }
    }
}
