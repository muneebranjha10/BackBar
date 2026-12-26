package com.backbar.crystal.center

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.*
import android.provider.MediaStore
import android.service.notification.NotificationListenerService
import android.view.*
import android.view.accessibility.AccessibilityManager
import android.window.OnBackInvokedDispatcher
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.systemui.DozeTracker
import com.backbar.crystal.xposed.systemui.GlassConfig
import com.backbar.crystal.xposed.systemui.WallpaperSurfaceSource
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/** Unlocked portrait surfaces. Only Home supplies an icon texture. SystemUI retains all notification data and actions. */
internal object GlassCenter {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var listener = WeakReference<NotificationListenerService>(null)
    @Volatile private var sessionRef = WeakReference<Session>(null)
    private var current: Session?
        get() = sessionRef.get()
        set(value) { sessionRef = WeakReference(value) }
    private var zone = 50
    private const val HOME = "com.sec.android.app.launcher"

    fun install(): Int {
        val service = HookEnv.findClass("com.android.systemui.statusbar.NotificationListener")
        var count = 0
        for (name in listOf("onListenerConnected","onNotificationPosted","onNotificationRemoved")) {
            count += service.hookAllAfter(name) { chain,_ ->
                val l = chain.thisObject as? NotificationListenerService ?: return@hookAllAfter
                if (name != "onListenerConnected" && listener.get() === l && current == null) return@hookAllAfter
                main.post { listener = WeakReference(l); current?.reload() }
            }
        }
        count += service.hookAllAfter("onListenerDisconnected") { _,_ ->
            main.post { listener.clear(); current?.close() }
        }
        ModulePrefs.addListener { main.post { if (!enabled()) current?.close() } }
        DozeTracker.addListener { if (DozeTracker.isDozing) main.post { current?.close() } }
        val type = HookEnv.findClass("com.android.systemui.statusbar.phone.PhoneStatusBarView") ?: return count
        val dispatch = type.findMethod("dispatchTouchEvent") {
            it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java))
        } ?: return count
        if (dispatch.intercept { chain ->
            val bar = chain.thisObject as? View
            val event = chain.args.firstOrNull() as? MotionEvent
            if (bar == null || event == null || !type.isInstance(bar) || Looper.myLooper() != Looper.getMainLooper())
                return@intercept chain.proceed()
            val handled = runCatching { touch(bar,event) }.getOrElse {
                current?.close()
                HookEnv.log("Glass Center gesture unavailable",it)
                false
            }
            if (handled) true else chain.proceed()
        } != null) count++
        return count
    }

    private fun enabled() = GlassConfig.enabled && !DozeTracker.isDozing &&
        ModulePrefs.boolean(PrefKeys.GLASS_CENTER,false)

    private fun safe(bar: View): Boolean {
        val ctx = bar.context
        val km = ctx.getSystemService(KeyguardManager::class.java) ?: return false
        val user = ctx.call("getUserId") as? Int ?: return false
        return CenterPolicy.eligible(enabled(), km.isKeyguardLocked || km.isDeviceLocked,
            ctx.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT,
            bar.isAttachedToWindow && bar.display?.displayId == 0 && bar.display?.state == Display.STATE_ON,
            user >= 0 && ActivityManager::class.java.callStatic("getCurrentUser") == user)
    }

    @Suppress("DEPRECATION")
    private fun foreground(ctx: Context) = ctx.getSystemService(ActivityManager::class.java)
        ?.getRunningTasks(1)?.firstOrNull()?.topActivity?.packageName

    private fun touch(bar: View, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!enabled() || current != null || bar.width <= 0 || e.x !in 0f..(bar.width*zone/100f) ||
                !safe(bar) ||
                bar.context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true)
                return false
            val l = listener.get() ?: return false
            val origin = foreground(bar.context) ?: return false
            if (origin == "com.android.systemui") return false
            val session = Session(bar,l,e.rawY,origin)
            current = session
            session.prepare()
        }
        val s = current ?: return false
        if (s.bar !== bar || s.released) return false
        if (e.pointerCount != 1 || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            s.close()
            return true
        }
        s.tracker.addMovement(e)
        s.bottom = (e.rawY-s.start).coerceAtLeast(0f)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            s.tracker.computeCurrentVelocity(1000)
            s.speed = s.tracker.yVelocity
            s.released = true
            if (s.bottom < ViewConfiguration.get(bar.context).scaledTouchSlop) { s.close(); return true }
        }
        s.update()
        return true
    }

    private fun homeImage(remote: IBinder?, wall: Bitmap): Bitmap? {
        val input = Parcel.obtain()
        val out = Parcel.obtain()
        try {
            if (remote?.transact(1,input,out,0) != true) return null
            val icons = out.readTypedObject(Bitmap.CREATOR) ?: return null
            val image = Bitmap.createBitmap(icons.width,icons.height,Bitmap.Config.ARGB_8888)
            Canvas(image).apply {
                drawPaint(Paint().apply { shader = Glass.fit(wall,width,height) })
                drawBitmap(icons,0f,0f,null)
            }
            return image
        } finally { input.recycle(); out.recycle() }
    }

    private class Session(val bar: View, val source: NotificationListenerService, val start: Float, val origin: String) : CoverView.Host {
        val tracker = VelocityTracker.obtain()
        val ctx = bar.context
        val wm = ctx.getSystemService(WindowManager::class.java)!!
        var released = false
        var speed = 0f
        var bottom = 0f
        var sheet: CoverView? = null
        private var ready = false
        private var unavailable = false
        private var registered = false
        private var loading = false
        private var changed = false
        private val timeout = Runnable { if (current === this && !ready) fallback() }
        private val abandoned = Runnable { if (current === this && !released) close() }
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { close() }
        }
        private val watch = object : Runnable {
            override fun run() {
                if (current !== this@Session) return
                if (!valid() || runCatching { foreground(ctx) }.getOrNull() != origin) { close(); return }
                main.postDelayed(this,250)
            }
        }
        private fun valid() = current === this && runCatching { safe(bar) }.getOrDefault(false)

        fun prepare() {
            ctx.registerReceiver(receiver,IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
                addAction("android.intent.action.USER_SWITCHED")
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            },Context.RECEIVER_NOT_EXPORTED)
            registered = true
            main.postDelayed(timeout,950)
            main.postDelayed(abandoned,15000)
            main.post(watch)
            val background = java.util.concurrent.atomic.AtomicReference(WallpaperSurfaceSource.recentHomeBitmap())
            if (origin == HOME && background.get() == null) WallpaperSurfaceSource.requestHome { if (current === this) background.set(it) }
            io.execute {
                runCatching {
                    val resolver = ctx.contentResolver
                    val settings = checkNotNull(resolver.call(PrefsContract.BASE_URI,"center_style",null,null))
                    val cfg = Cfg.read(settings)
                    val wallpaper = checkNotNull(resolver.openFileDescriptor(PrefsContract.PIN_WALLPAPER_URI,"r")?.use {
                        BitmapFactory.decodeFileDescriptor(it.fileDescriptor)
                    })
                    val font = if (cfg.style != Cfg.CUSTOM) null else runCatching {
                        resolver.openFileDescriptor(PrefsContract.BASE_URI.buildUpon().appendPath("center_font").build(),"r")
                            ?.use { Typeface.Builder(it.fileDescriptor).build() }
                    }.getOrNull()
                    val shot = if (origin != HOME) null else runCatching { homeImage(settings.getBinder("home"), background.get() ?: wallpaper) }.getOrNull()
                    val rows = rows(cfg)
                    main.post {
                        if (!valid()) { close(); return@post }
                        runCatching { attach(cfg,wallpaper,shot,font,rows) }.onFailure {
                            HookEnv.log("Glass Center attach failed",it)
                            fallback()
                        }
                    }
                }.onFailure { main.post { fallback() } }
            }
        }

        private fun attach(cfg: Cfg, wall: Bitmap, shot: Bitmap?, font: Typeface?, rows: List<CoverView.Note>) {
            zone = cfg.zone
            if (unavailable) return fallback()
            val v = CoverView(ctx,this)
            sheet = v
            v.cfg = cfg
            v.custom = font
            v.images(wall,shot)
            v.notes.addAll(rows)
            val lp = WindowManager.LayoutParams(-1,-1,2017,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            lp.setFitInsetsTypes(0)
            lp.title = "LiquidBar Notification Center"
            wm.addView(v,lp)
            v.requestFocus()
            v.post {
                if (!valid()) { close(); return@post }
                ready = true
                main.removeCallbacks(timeout)
                runCatching {
                    v.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                        if (current === this) v.settle(false,0f)
                    }
                }
                update()
                reload()
            }
        }

        fun update() {
            if (unavailable) {
                if (released || bottom > ViewConfiguration.get(ctx).scaledTouchSlop) fallback()
                return
            }
            if (!ready) return
            val v = sheet ?: return
            v.pull(bottom)
            if (released) v.release(speed)
        }

        private fun rows(cfg: Cfg): List<CoverView.Note> {
            val all = checkNotNull(source.activeNotifications)
                .filter { it.user == android.os.Process.myUserHandle() && it.packageName != "com.android.systemui" }
            val children = all.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.map { it.groupKey }.toSet()
            val pm = ctx.packageManager
            return all.sortedByDescending { it.postTime }.asSequence().mapNotNull { n ->
                runCatching {
                    val x = n.notification
                    if (x.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 ||
                        (x.flags and Notification.FLAG_GROUP_SUMMARY != 0 && n.groupKey in children)) return@runCatching null
                    val appName = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(n.packageName,0)).toString() }.getOrDefault(n.packageName)
                    CoverView.Note().apply {
                        app = appName
                        key = n.key
                        title = if (cfg.previews) x.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.take(200) ?: appName else appName
                        text = if (cfg.previews) (x.extras.getCharSequence(Notification.EXTRA_TEXT)
                            ?: x.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.take(400).orEmpty() else ""
                        val mins = (System.currentTimeMillis()-n.postTime)/60000
                        `when` = when { mins <= 0 -> "now"; mins < 60 -> "${mins}m"; mins < 1440 -> "${mins/60}h"; else -> "${mins/1440}d" }
                        open = x.contentIntent
                        clearable = n.isClearable
                        icon = runCatching {
                            val d = pm.getApplicationIcon(n.packageName)
                            Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888).also {
                                d.setBounds(0,0,96,96)
                                d.draw(Canvas(it))
                            }
                        }.getOrNull()
                    }
                }.getOrNull()
            }.take(20).toList()
        }

        private val refresh = Runnable { reload() }
        fun reload() {
            val v = sheet ?: return
            if (loading) { changed = true; return }
            main.removeCallbacks(refresh)
            if (v.busy()) { main.postDelayed(refresh,180); return }
            loading = true
            changed = false
            io.execute {
                val next = runCatching { rows(v.cfg) }.getOrNull()
                main.post {
                    loading = false
                    if (!valid()) { close(); return@post }
                    if (next == null) { fallback(); return@post }
                    if (!v.busy()) { v.notes.clear(); v.notes.addAll(next); v.invalidate() }
                    main.postDelayed(refresh,if (changed || v.busy()) 180L else 60000L - System.currentTimeMillis()%60000L)
                }
            }
        }

        fun close() {
            if (current !== this) return
            current = null
            main.removeCallbacks(refresh)
            main.removeCallbacks(watch)
            main.removeCallbacks(abandoned)
            main.removeCallbacks(timeout)
            if (registered) runCatching { ctx.unregisterReceiver(receiver) }
            tracker.recycle()
            sheet?.let { runCatching { wm.removeViewImmediate(it) } }
            sheet = null
        }
        private fun fallback() {
            val expand = valid() && bottom > ViewConfiguration.get(ctx).scaledTouchSlop
            if (!expand && !released && valid() && sheet == null) {
                unavailable = true
                return
            }
            close()
            if (expand) runCatching { ctx.getSystemService("statusbar").call("expandNotificationsPanel") }
        }
        override fun closed() = close()
        override fun closingHome() {
            if (origin != HOME || !valid() || !ready) return
            val panel = sheet ?: return
            // Return focus before the last glass frame. Keep consuming touch
            // until removal so a release cannot tap the underlying Home.
            runCatching {
                if (foreground(ctx) != HOME) return
                val lp = panel.layoutParams as WindowManager.LayoutParams
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                wm.updateViewLayout(panel,lp)
                com.backbar.crystal.xposed.bixby.HomeLens.centerDismissed(ctx)
            }.onFailure { HookEnv.log("Home reveal unavailable",it) }
        }
        override fun dismissed() = close()
        override fun open(n: CoverView.Note) {
            if (!valid()) return close()
            val pending = n.open as? PendingIntent ?: return fallback()
            close()
            runCatching {
                val options = ActivityOptions.makeBasic()
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
                pending.send(ctx,0,null,null,null,null,options.toBundle())
            }
        }
        override fun dismiss(n: CoverView.Note) {
            if (valid() && n.clearable) runCatching { source.cancelNotification(n.key) }
        }
        override fun camera() = launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        override fun edit() = launch(Intent().setClassName("com.backbar.crystal","com.backbar.crystal.center.CenterSettings"))
        private fun launch(intent: Intent) {
            if (!valid()) return close()
            close()
            runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        override fun torch() {
            if (!valid()) return
            runCatching {
                if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
                val cm = ctx.getSystemService(CameraManager::class.java) ?: return
                val id = cm.cameraIdList.firstOrNull {
                    cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return
                val cb = object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        if (id != cameraId) return
                        cm.unregisterTorchCallback(this)
                        if (valid()) runCatching { cm.setTorchMode(id,!enabled) }
                    }
                }
                cm.registerTorchCallback(cb,main)
                main.postDelayed({ runCatching { cm.unregisterTorchCallback(cb) } },1000)
            }
        }
    }
}
