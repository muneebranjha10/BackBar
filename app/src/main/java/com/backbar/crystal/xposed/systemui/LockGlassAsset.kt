package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.backbar.crystal.data.source.PrefsContract
import android.graphics.BitmapFactory
import com.backbar.crystal.xposed.hook.openHostWallpaper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.navbar.LockscreenHomeIndicator
import com.backbar.crystal.xposed.hook.Guard
import java.util.concurrent.Executors
import kotlin.math.ceil

/**
 * Prefer an explicit photo, then the current lock engine or its wallpaper file.
 * No screenshots or window reads. Decode one small shared texture off the
 * draw thread. Invalidate pending work and discard it on user/screen changes.
 */
internal object LockGlassAsset {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "LiquidGlassAsset").apply { isDaemon = true }
    }
    private var epoch = 0L
    private var owner = -1
    private var loading = false
    private var retryAfter = 0L
    private var retryIndex = 0
    private val retry = Runnable {
        if (allowed() && !loading && image == null && !remoteReady()) {
            retryAfter = 0L
            refreshMaterials()
        }
    }
    private fun remoteReady() = provider != null && SamsungLockWallpaper.latest(owner) != null
    private var listening = false
    private var image: Bitmap? = null
    private var selected = false
    private var provider: String? = null
    fun remotePackage(user: Int): String? =
        if (user >= 0 && user == owner && !selected) provider else null
    private var primary: Int? = null
    private var application = java.lang.ref.WeakReference<Context>(null)
    private var sourceId: Int? = null
    private fun readSourceId(app: Context): Int? = runCatching {
        val manager = WallpaperManager.getInstance(app)
        val lock = manager.getWallpaperId(WallpaperManager.FLAG_LOCK)
        val home = if (lock == -1) manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM) else -1
        if (lock == -1 && !manager.isSharedLockPhoto(lock,home)) null
        else WallpaperPolicy.sourceId(lock,home)
    }.getOrNull()

    // Some releases deliver a color event without the wallpaper broadcast.
    // Recheck identity off the draw thread. Ordinary animated color changes
    // must not continually discard a working lens.
    private val updateColors = Runnable {
        val app = application.get() ?: return@Runnable
        val user = owner
        val request = epoch
        if (selected || user < 0 || !allowed()) return@Runnable
        worker.execute {
            val current = if (sameUser(user)) readSourceId(app) else null
            main.post {
                if (epoch != request || owner != user || !sameUser(user) || selected || !allowed()) return@post
                if (current != null && current != sourceId) {
                    invalidateSource(app,false)
                } else if (image == null && !loading && !remoteReady()) {
                    retryAfter = 0L
                    refreshMaterials()
                }
            }
        }
    }

    private val colors = WallpaperManager.OnColorsChangedListener { _, which ->
        if ((which and (WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM)) != 0 && !selected &&
            owner >= 0 && allowed()) {
            main.removeCallbacks(updateColors)
            main.postDelayed(updateColors, 350L)
        }
    }

    fun picked(user: Int) = owner == user && selected && image?.isRecycled == false

    // A service outside SystemUI may publish colors without sharing pixels.
    // The fallback is a tint, never counted as a real wallpaper frame.
    fun lockColor(host: View): Int? {
        val color = primary ?: return null
        if (host.display?.displayId != 0 || !allowed() || host.context.call("getUserId") != owner ||
            !sameUser(owner)) return null
        return color
    }
    private val photoObserver = object : android.database.ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { clear() }
    }
    private val location = IntArray(2)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val sleeping = intent.action == Intent.ACTION_SCREEN_OFF
            if (intent.action == Intent.ACTION_SCREEN_ON || intent.action == Intent.ACTION_USER_UNLOCKED) {
                retryIndex = 0
                retryAfter = 0L
                refreshMaterials()
                return
            }
            invalidateSource(context,sleeping)
        }
    }

    private fun invalidateSource(context: Context, sleeping: Boolean) {
        if (!sleeping) Guard.run("Wallpaper.tracker",Unit) { LockWallpaperTracker.wallpaperChanged(context) }
        WallpaperSurfaceSource.forgetLockFrame()
        Guard.run("Wallpaper.indicator",Unit) { LockscreenHomeIndicator.wallpaperChanged(sleeping) }
        clear()
    }

    fun watch(context: Context) {
        if (listening) return
        val app = context.applicationContext ?: return
        listening = runCatching {
            val actions = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_UNLOCKED)
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
                addAction("android.intent.action.USER_SWITCHED")
            }
            application = java.lang.ref.WeakReference(app)
            app.registerReceiver(receiver,actions,Context.RECEIVER_NOT_EXPORTED)
            runCatching { WallpaperManager.getInstance(app).addOnColorsChangedListener(colors,main) }
            runCatching { app.contentResolver.registerContentObserver(PrefsContract.PIN_WALLPAPER_URI,false,photoObserver) }
            true
        }.getOrDefault(false)
    }

    fun allowed() = WallpaperPolicy.allowGlass(
        GlassConfig.enabled,DozeTracker.isDozing,GlassConfig.pinKeyMotion,
        GlassConfig.lockCardGlass || GlassConfig.iosNotificationCenter,
        ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR,false)
    )

    private fun sameUser(user: Int) =
        user >= 0 && ActivityManager::class.java.callStatic("getCurrentUser") == user

    private fun refreshMaterials() {
        IosNotificationCards.forgetWallpaper()
        if (GlassConfig.lockCardGlass || GlassConfig.iosNotificationCenter) IosNotificationCards.refresh()
        PinKeyMotion.onBackdropChanged()
        LockscreenHomeIndicator.textureChanged()
    }

    private fun clear() {
        main.removeCallbacks(retry)
        retryIndex = 0
        epoch++
        owner = -1
        loading = false
        retryAfter = 0L
        selected = false
        provider = null
        sourceId = null
        SamsungLockWallpaper.clear()
        primary = null
        main.removeCallbacks(updateColors)
        image = null
        refreshMaterials()
    }

    fun resolve(root: View, user: Int, tracked: BackdropFrame?,
                surface: BackdropFrame?, moving: Boolean): BackdropFrame? {
        val photo = frame(root,user)
        val verified = sourceId
        val current = if (moving || WallpaperPolicy.sameTexture(verified,
            LockWallpaperTracker.sourceWallpaperId,LockWallpaperTracker.sourceUser,user))
            tracked else null
        return LiveGlassPolicy.choose(photo, picked(user), current, surface, moving,
            verifiedStatic = verified != null && owner == user)
    }

    fun frame(root: View, user: Int): BackdropFrame? {
        if (Looper.myLooper() != Looper.getMainLooper() || !allowed() || user < 0 ||
            !root.isAttachedToWindow || !root.isShown || root.display?.displayId != 0 ||
            root.width <= 0 || root.height <= 0 || root.display?.state != android.view.Display.STATE_ON) return null
        if (user != owner) {
            if (owner != -1) clear()
            owner = user
        }
        val current = image?.takeUnless { it.isRecycled }
        if (current == null) {
            if (!loading && SystemClock.uptimeMillis() >= retryAfter && !remoteReady()) {
                val app = root.context.applicationContext ?: return null
                loading = true
                val request = epoch
                main.post { load(app, user, request) }
            }
            return null
        }
        val scale = maxOf(root.width.toDouble() / current.width, root.height.toDouble() / current.height)
        val w = ceil(current.width * scale).toInt()
        val h = ceil(current.height * scale).toInt()
        root.getLocationOnScreen(location)
        val left = location[0] + (root.width - w) / 2
        val top = location[1] + (root.height - h) / 2
        return BackdropFrame(current, Rect(left, top, left+w, top+h), current.width.toFloat() / w)
    }

    // Runs only on the wallpaper worker. Never use a home image for a dedicated
    // lock service, even when the vendor reports a missing lock wallpaper ID.
    private fun staticPhoto(app: Context, id: Int): Bitmap? {
        val manager = WallpaperManager.getInstance(app)
        val which = if (id > 0) WallpaperManager.FLAG_LOCK else {
            if (!manager.isSharedLockPhoto(manager.getWallpaperId(WallpaperManager.FLAG_LOCK),
                    manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM))) return null
            WallpaperManager.FLAG_SYSTEM
        }
        val info = manager.getWallpaperInfo(which)
        if (info != null && (info.packageName != SystemUiModule.PACKAGE ||
            info.serviceName != SystemUiModule.PACKAGE + ".wallpapers.ImageWallpaper")) return null
        return manager.openHostWallpaper(which)?.use { fd ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(fd.fileDescriptor, null, options)
            val extent = maxOf(options.outWidth, options.outHeight)
            if (minOf(options.outWidth, options.outHeight) <= 0 || extent > 32768) return@use null
            while (extent / options.inSampleSize > 1536) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            BitmapFactory.decodeFileDescriptor(fd.fileDescriptor, null, options)
        }
    }

    private fun load(app: Context, user: Int, request: Long) {
        if (request != epoch) return
        retryAfter = SystemClock.uptimeMillis() + 30_000L
        if (!allowed() || (app.call("getUserId") ?: android.os.Process.myUserHandle().call("getIdentifier")) != user || !sameUser(user)) {
            loading = false
            return
        }
        watch(app)
        // Loading is safe even if an OEM refused an observer.
        worker.execute {
            val picked = runCatching {
                if (!sameUser(user)) return@runCatching null
                app.contentResolver.openFileDescriptor(PrefsContract.PIN_WALLPAPER_URI,"r")?.use {
                    BitmapFactory.decodeFileDescriptor(it.fileDescriptor)
                }
            }.getOrNull()
            val source = if (picked == null && sameUser(user)) readSourceId(app) else null
            val service = if (picked == null && sameUser(user)) runCatching {
                val manager = WallpaperManager.getInstance(app)
                val lock = manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)
                val info = if (lock == null && manager.getWallpaperId(WallpaperManager.FLAG_LOCK) == -1)
                    manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) else lock
                LockFrost.provider(info?.packageName, info?.serviceName)
            }.getOrNull() else null
            val automatic = if (source != null && service == null && sameUser(user))
                runCatching { staticPhoto(app,source) }.getOrNull() else null
            val stable = source == null || readSourceId(app) == source
            val result = picked ?: automatic?.takeIf { stable }
            val tint = if (result == null && sameUser(user)) runCatching {
                WallpaperManager.getInstance(app).getWallpaperColors(WallpaperManager.FLAG_LOCK)
                    ?.primaryColor?.toArgb()
            }.getOrNull() else null
            main.post {
                if (epoch != request) return@post
                loading = false
                if (!WallpaperPolicy.sameRequest(epoch,request,owner,user,allowed() && sameUser(user))) {
                    retryAfter = 0L
                    return@post
                }
                val validId = source.takeIf { stable }
                val tintChanged = primary != tint || provider != service || validId != sourceId
                sourceId = validId
                if (provider != service) SamsungLockWallpaper.clear()
                provider = service
                primary = tint
                if (result == null) {
                    if (tintChanged) refreshMaterials()
                    // Provider startup and the first draw can race on wake.
                    // Retry only within the bounded backoff window.
                    // While an animated surface is active, avoid decoding
                    // the wallpaper file again on every startup retry.
                    if (service != null && SamsungLockWallpaper.latest(user) != null) return@post
                    val delay = WallpaperPolicy.retryDelay(retryIndex) ?: return@post
                    retryIndex++
                    retryAfter = SystemClock.uptimeMillis() + delay
                    main.removeCallbacks(retry)
                    main.postDelayed(retry,delay)
                    return@post
                }
                main.removeCallbacks(retry)
                retryIndex = 0
                selected = picked != null
                image = result
                refreshMaterials()
            }
        }
    }

}

/** Only accept the bundled SystemUI static renderer when the lock has no ID. */
internal fun WallpaperManager.isSharedLockPhoto(lockId: Int, homeId: Int): Boolean {
    if (lockId != -1 || homeId <= 0) return false
    val info = getWallpaperInfo(WallpaperManager.FLAG_LOCK)
    val dedicated = info != null && (info.packageName != SystemUiModule.PACKAGE ||
        info.serviceName != SystemUiModule.PACKAGE + ".wallpapers.ImageWallpaper")
    return WallpaperPolicy.sharedLock(lockId,homeId,dedicated)
}
