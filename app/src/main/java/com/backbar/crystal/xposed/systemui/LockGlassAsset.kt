package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.openHostWallpaper
import com.backbar.crystal.xposed.navbar.LockscreenHomeIndicator
import com.backbar.crystal.xposed.hook.Guard
import java.util.concurrent.Executors
import kotlin.math.ceil

/**
 * Static lock-wallpaper fallback when the engine has no usable texture.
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
    private val retry = Runnable { if (allowed() && !loading && image == null) refreshMaterials() }
    private var listening = false
    private var image: Bitmap? = null
    private val location = IntArray(2)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val sleeping = intent.action == Intent.ACTION_SCREEN_OFF
            if (!sleeping) {
                Guard.run("Wallpaper.tracker",Unit) { LockWallpaperTracker.wallpaperChanged(context) }
            }
            WallpaperSurfaceSource.forgetLockFrame()
            IosNotificationCards.forgetWallpaper()
            Guard.run("Wallpaper.indicator",Unit) {
                LockscreenHomeIndicator.wallpaperChanged(sleeping)
            }
            clear()
        }
    }

    fun watch(context: Context) {
        if (listening) return
        val app = context.applicationContext ?: return
        listening = runCatching {
            val actions = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
                addAction("android.intent.action.USER_SWITCHED")
            }
            app.registerReceiver(receiver,actions,Context.RECEIVER_NOT_EXPORTED)
            true
        }.getOrDefault(false)
    }

    private fun allowed() = GlassConfig.enabled && !DozeTracker.isDozing &&
        (GlassConfig.pinKeyMotion || GlassConfig.stackNotifications || GlassConfig.iosNotificationCenter)

    private fun sameUser(user: Int) =
        user >= 0 && ActivityManager::class.java.callStatic("getCurrentUser") == user

    private fun refreshMaterials() {
        IosNotificationCards.refresh()
        PinKeyMotion.onBackdropChanged()
    }

    private fun clear() {
        main.removeCallbacks(retry)
        retryIndex = 0
        epoch++
        owner = -1
        loading = false
        retryAfter = 0L
        image = null
        refreshMaterials()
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
            if (!loading && SystemClock.uptimeMillis() >= retryAfter) {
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

    private fun load(app: Context, user: Int, request: Long) {
        if (request != epoch) return
        retryAfter = SystemClock.uptimeMillis() + 30_000L
        if (!allowed() || app.call("getUserId") != user || !sameUser(user)) {
            loading = false
            return
        }
        watch(app)
        if (!listening) { loading = false; return }
        worker.execute {
            val result = runCatching {
                if (sameUser(user)) readStatic(app) else null
            }.getOrNull()
            main.post {
                if (epoch != request) return@post
                loading = false
                if (!allowed() || owner != user || !sameUser(user)) return@post
                if (result == null) {
                    val delay = WallpaperPolicy.retryDelay(retryIndex) ?: return@post
                    retryIndex++
                    retryAfter = SystemClock.uptimeMillis() + delay
                    main.removeCallbacks(retry)
                    main.postDelayed(retry,delay)
                    return@post
                }
                main.removeCallbacks(retry)
                retryIndex = 0
                image = result
                refreshMaterials()
            }
        }
    }

    private fun readStatic(app: Context): Bitmap? {
        val manager = WallpaperManager.getInstance(app)
        val lock = WallpaperManager.FLAG_LOCK
        if (manager.getWallpaperInfo(lock) != null) return null
        val which = if (manager.getWallpaperId(lock) > 0) lock else WallpaperManager.FLAG_SYSTEM
        if (manager.getWallpaperId(which) <= 0 || manager.getWallpaperInfo(which) != null) return null
        return manager.openHostWallpaper(which)?.use { file ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)
            val largest = maxOf(options.outWidth, options.outHeight)
            if (minOf(options.outWidth, options.outHeight) <= 0 || largest > 65536) return@use null
            options.inSampleSize = 1
            // Preserve leaf-sized detail for refraction on tall phone displays.
            // Cap the shared ARGB texture at roughly 12 MiB.
            val pixels = options.outWidth.toLong() * options.outHeight
            while (largest > 3072 * options.inSampleSize ||
                pixels > 3_145_728L * options.inSampleSize * options.inSampleSize) {
                options.inSampleSize *= 2
            }
            options.inJustDecodeBounds = false
            BitmapFactory.decodeFileDescriptor(file.fileDescriptor, null, options)
        }
    }
}
