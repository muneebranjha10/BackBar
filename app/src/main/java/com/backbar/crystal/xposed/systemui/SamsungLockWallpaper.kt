package com.backbar.crystal.xposed.systemui

import android.app.BroadcastOptions
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.service.wallpaper.WallpaperService
import android.view.Display
import android.view.PixelCopy
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

private fun wallpaperPeer(context: Context, name: String): Int = runCatching {
    val uid = when (name) {
        LockFrost.UI, LockFrost.PACKAGE ->
            context.packageManager.getPackageUid(name, PackageManager.MATCH_SYSTEM_ONLY)
        LockFrost.GEOMETRY -> {
            // Geometry is user-installed. Resolve the specific bound service
            // rather than accepting arbitrary packages or cross-user UIDs.
            val component = android.content.ComponentName(name, LockFrost.GEOMETRY_SERVICE)
            val service = context.packageManager.getServiceInfo(component, 0)
            if (service.permission != android.Manifest.permission.BIND_WALLPAPER ||
                !service.enabled || !service.applicationInfo.enabled) return@runCatching -1
            service.applicationInfo.uid
        }
        else -> return@runCatching -1
    }
    if (UserHandle.getUserHandleForUid(uid) == Process.myUserHandle()) uid else -1
}.getOrDefault(-1)

/**
 * Runs only when the owner explicitly scopes a supported wallpaper package.
 * The receiver accepts a single same-user SystemUI endpoint, never a bitmap.
 * Only visible, non-preview lock wallpaper surfaces can produce a sample.
 */
internal object SamsungWallpaperProvider {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r,"LiquidBarLockFrost").apply { isDaemon = true }
    }
    private val engines = ArrayList<WeakReference<WallpaperService.Engine>>()
    private var registered = false
    private var uiUid = -1
    private var busy = false
    private var next = 0L

    fun install(pkg: String) {
        val names = when (pkg) {
            LockFrost.PACKAGE -> listOf("$pkg.layered.LayeredWallpaperService","$pkg.unified.UnifiedWallpaperService")
            LockFrost.GEOMETRY -> listOf(LockFrost.GEOMETRY_SERVICE)
            else -> return
        }
        val methods = names.mapNotNull { name ->
            HookEnv.findClass(name)?.findMethod("onCreateEngine") {
                it.parameterCount == 0 && WallpaperService.Engine::class.java.isAssignableFrom(it.returnType) &&
                    !java.lang.reflect.Modifier.isAbstract(it.modifiers)
            }
        }.distinct()
        for (factory in methods) factory.intercept { chain ->
            val result = chain.proceed()
            val service = chain.thisObject as? WallpaperService
            if (service != null && result is WallpaperService.Engine) {
                main.post { runCatching { observe(service,result) } }
            }
            result
        }
    }

    private fun observe(service: WallpaperService, engine: WallpaperService.Engine) {
        val app = service.applicationContext ?: return
        if (LockFrost.provider(app.packageName, service.javaClass.name) == null) return
        engines.removeAll { it.get() == null || it.get() === engine }
        engines.add(WeakReference(engine))
        if (registered) return
        uiUid = wallpaperPeer(app, LockFrost.UI)
        if (uiUid <= 0) return
        app.registerReceiver(connect,IntentFilter(LockFrost.ACTION),Context.RECEIVER_EXPORTED)
        registered = true
    }

    private val connect = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != LockFrost.ACTION || intent.getPackage() != context.packageName ||
                sentFromUid != uiUid || sentFromPackage != LockFrost.UI) return
            runCatching {
                val endpoint = intent.getParcelableExtra("client",Messenger::class.java) ?: return@runCatching
                request(endpoint,intent.getIntExtra("ticket",0))
            }
        }
    }

    private val server = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.sendingUid == uiUid && uiUid > 0 && message.what == LockFrost.REQUEST)
            runCatching { message.replyTo?.let { request(it,message.arg1) } }
        true
    })

    private fun available(e: WallpaperService.Engine) = runCatching {
        val display = e.displayContext?.display
        LockFrost.eligible(e.wallpaperFlags and WallpaperManager.FLAG_LOCK != 0,
            e.isPreview,e.isVisible,display?.displayId == 0,display?.state == Display.STATE_ON)
    }.getOrDefault(false)

    private fun request(reply: Messenger, ticket: Int) {
        val now = SystemClock.uptimeMillis()
        if (busy || ticket <= 0 || now < next) return
        next = now + LockFrost.PERIOD - 15L
        val engine = engines.asReversed().firstNotNullOfOrNull { it.get()?.takeIf(::available) } ?: return
        val holder = engine.surfaceHolder
        val surface = holder.surface ?: return
        if (!surface.isValid) return
        val size = LockFrost.grid(holder.surfaceFrame.width(),holder.surfaceFrame.height()) ?: return
        val geometry = engine.javaClass.name.startsWith(LockFrost.GEOMETRY_SERVICE + "\$")
        val bitmap = Bitmap.createBitmap(size.w,size.h,Bitmap.Config.ARGB_8888)
        busy = true
        try {
            PixelCopy.request(surface,bitmap,{ status ->
                if (status != PixelCopy.SUCCESS || !available(engine)) {
                    busy = false
                    bitmap.recycle()
                } else {
                    worker.execute {
                        val pixels = runCatching {
                            val data = IntArray(size.w * size.h)
                            bitmap.getPixels(data,0,size.w,0,0,size.w,size.h)
                            // PixelCopy already downsamples Geometry by ~13x.
                            // Extra filtering erases the facets at the moving rim.
                            if (!geometry) LockFrost.soften(data,size.w,size.h)
                            data
                        }.getOrNull()
                        bitmap.recycle()
                        main.post {
                            busy = false
                            if (pixels != null && available(engine) &&
                                SystemClock.uptimeMillis()-now in 0L..LockFrost.TIMEOUT) runCatching {
                                val result = Message.obtain(null,LockFrost.RESULT,ticket,size.w)
                                result.data = Bundle().apply {
                                    putInt("height",size.h)
                                    putIntArray("frost",pixels)
                                }
                                result.replyTo = server
                                reply.send(result)
                            }
                        }
                    }
                }
            },main)
        } catch (_: Throwable) {
            busy = false
            bitmap.recycle()
        }
    }
}

/** Pull-only SystemUI endpoint. One pending request, with no files or polling
 * when the glass surfaces aren't being drawn. Never expose a SystemUI view. */
internal object SamsungLockWallpaper {
    private var peer: Messenger? = null
    private var provider: String? = null
    private var expected = -1
    private var ticket = 0
    private var issued = -1L
    private var reconnect = 0L
    private var owner = -1
    private var result: Bitmap? = null
    private var received = 0L
    private var done: ((Bitmap) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private val timeout = Runnable {
        done = null
        peer = null
        expected = -1
    }
    private val client = Messenger(Handler(Looper.getMainLooper()) { msg ->
        runCatching { accept(msg) }
        true
    })

    private fun accept(msg: Message) {
        val callback = done ?: return
        val now = SystemClock.uptimeMillis()
        if (msg.what != LockFrost.RESULT || !LockFrost.accepts(msg.sendingUid,expected,
                ticket,msg.arg1,now-issued)) return
        val w = msg.arg2
        val h = msg.data.getInt("height")
        val colors = msg.data.getIntArray("frost") ?: return
        if (!LockFrost.valid(w,h,colors.size)) return
        val b = Bitmap.createBitmap(colors,w,h,Bitmap.Config.ARGB_8888)
        main.removeCallbacks(timeout)
        done = null
        peer = msg.replyTo
        if (provider == null || provider != LockGlassAsset.remotePackage(owner) || DozeTracker.isDozing || !GlassConfig.enabled) return
        result = b
        received = now
        callback(b)
    }

    fun clear() {
        main.removeCallbacks(timeout)
        done = null
        peer = null
        owner = -1
        expected = -1
        provider = null
        received = 0L
        result = null
        reconnect = 0L
    }

    fun latest(user: Int) = result?.takeIf {
        !it.isRecycled && LockFrost.current(SystemClock.uptimeMillis() - received,
            owner == user && provider != null && provider == LockGlassAsset.remotePackage(user))
    }

    fun request(context: Context,user: Int,callback: (Bitmap) -> Unit) {
        val app = context.applicationContext ?: return
        val source = LockGlassAsset.remotePackage(user) ?: return
        if (owner != user || provider != source) {
            clear()
            owner = user
            provider = source
        }
        val now = SystemClock.uptimeMillis()
        if (done != null || app.packageName != LockFrost.UI ||
            app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true) return
        if (peer == null && now < reconnect) return
        if (expected <= 0) expected = wallpaperPeer(app,source)
        if (expected <= 0) { reconnect = now + 3000L; return }
        ticket = if (ticket == Int.MAX_VALUE) 1 else ticket+1
        issued = now
        done = callback
        main.postDelayed(timeout,LockFrost.TIMEOUT)
        runCatching {
            val connected = peer
            if (connected != null) {
                val m = Message.obtain(null,LockFrost.REQUEST,ticket,0)
                m.replyTo = client
                connected.send(m)
            } else {
                reconnect = now + 1100L
                val intent = Intent(LockFrost.ACTION).setPackage(source)
                    .putExtra("client",client).putExtra("ticket",ticket)
                val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
                app.sendBroadcast(intent,null,options.toBundle())
            }
        }.onFailure { main.removeCallbacks(timeout); timeout.run() }
    }
}
