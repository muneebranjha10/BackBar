package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceHolder
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * Optional wallpaper-only texture source. Uses the public PixelCopy API,
 * never captures the shade, display, credentials, or protected layers.
 * If the wallpaper service is in another process, it remains unavailable.
 */
internal object WallpaperSurfaceSource {
    private const val TAG = "LiquidBarWallpaper"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var engine: WeakReference<Any>? = null
    private var homeEngine: WeakReference<Any>? = null
    private var homeBusy = false
    private var recentHome: Bitmap? = null
    private var recentHomeAt = 0L
    private var recentHomeEngine: WeakReference<Any>? = null
    private var homeStatus = ""
    private fun reportHome(status: String) {
        if (homeStatus != status) { homeStatus = status; Log.i(TAG,status) }
    }
    private var lastHomeRequest = -1000L
    private var busy = false
    private var nextRequest = 0L
    private var lastStatus = ""
    private var recent: Bitmap? = null
    @Volatile private var lockEpoch = 0L
    fun forgetLockFrame() {
        lockEpoch++
        recent = null
        recentEngine = null
        nextRequest = 0L
    }
    private var recentAt = 0L
    private var recentIsCover = false
    private var recentEngine: WeakReference<Any>? = null
    private fun report(status: String) {
        if (status != lastStatus) { lastStatus = status; Log.i(TAG, status) }
    }
    fun install(): Int {
        var count = 0
        for (name in listOf("IntegratedEngine", "CanvasEngine")) {
            val type = HookEnv.findClass("com.android.systemui.wallpapers.ImageWallpaper\$" + name)
            for (method in listOf("onSurfaceCreated", "onSurfaceChanged", "onCreate",
                    "onVisibilityChanged", "onSurfaceRedrawNeeded", "onWallpaperFlagsChanged")) {
                count += type.hookAllAfter(method) { chain, _ ->
                    val candidate = chain.thisObject ?: return@hookAllAfter
                    main.post {
                        Guard.run("$TAG.surface", Unit) {
                            if (eligible(candidate)) {
                                val changed = engine?.get() !== candidate
                                if (changed || method == "onWallpaperFlagsChanged") {
                                    forgetLockFrame()
                                    engine = WeakReference(candidate)
                                }
                                if (changed || method == "onWallpaperFlagsChanged" || method == "onSurfaceCreated" ||
                                    method == "onVisibilityChanged" && candidate.call("isVisible") == true)
                                    IosNotificationCards.wallpaperReady()
                            } else if (engine?.get() === candidate) {
                                engine = null
                                forgetLockFrame()
                                IosNotificationCards.wallpaperReady()
                            }
                            if (eligibleHome(candidate)) homeEngine = WeakReference(candidate)
                        }
                    }
                }
            }
            for (method in listOf("onDestroy", "onSurfaceDestroyed")) {
                count += type.hookAllAfter(method) { chain, _ ->
                    val old = chain.thisObject ?: return@hookAllAfter
                    main.post {
                        if (engine?.get() === old) {
                            engine = null
                            forgetLockFrame()
                            IosNotificationCards.wallpaperReady()
                        }
                        if (homeEngine?.get() === old) {
                            homeEngine = null; recentHome = null; recentHomeEngine = null
                        }
                    }
                }
            }
        }
        Log.i(TAG, "Wallpaper-only source hooks=$count")
        return count
    }
    fun animatedLock(): Boolean {
        val current = engine?.get() ?: return false
        val sub = current.field("mSubEngine") ?: return false
        if (LiveGlassPolicy.animated(sub.javaClass.name)) return true
        if (sub.javaClass.name != "com.android.systemui.wallpaper.engines.multipack.MultipackEngine")
            return false
        return LiveGlassPolicy.animated(sub.field("mSubEngine")?.javaClass?.name)
    }

    private fun eligible(e: Any) = matches(e,WallpaperManager.FLAG_LOCK)
    private fun eligibleHome(e: Any) = matches(e,WallpaperManager.FLAG_SYSTEM)

    private fun matches(e: Any, flag: Int): Boolean {
        val which = e.call("getWhich") as? Int ?: e.call("getWallpaperFlags") as? Int ?: return false
        if (which and flag == 0) return false
        val ctx = e.call("getDisplayContext") as? android.content.Context
        val user = e.call("getMyUserId") as? Int ?: ctx.call("getUserId") as? Int ?: return false
        val display = e.call("getMyDisplayId") as? Int ?: runCatching { ctx?.display?.displayId }.getOrNull()
        return display == 0 && user >= 0 && ActivityManager::class.java.callStatic("getCurrentUser") == user
    }

    fun recentHomeBitmap(): Bitmap? {
        val e = homeEngine?.get() ?: return null
        if (!eligibleHome(e) || recentHomeEngine?.get() !== e ||
            SystemClock.uptimeMillis()-recentHomeAt > 1500L) return null
        return recentHome?.takeUnless { it.isRecycled }
    }

    /** Only the wallpaper service's own home surface, never the launcher
     * contents, display, notification shade or a protected surface. */
    fun requestHome(onFrame: (Bitmap) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper() || homeBusy) return
        val now = SystemClock.uptimeMillis()
        if (now-lastHomeRequest < 80L) return
        lastHomeRequest = now
        val e = homeEngine?.get()
        if (e == null || !eligibleHome(e)) { reportHome("No eligible local home wallpaper surface"); return }
        val holder = e.call("getSurfaceHolder") as? SurfaceHolder ?: return
        val surface = holder.surface ?: return
        val rect = holder.surfaceFrame
        if (!surface.isValid || rect.isEmpty) { reportHome("Home wallpaper surface not ready"); return }
        val scale = minOf(1f,720f/maxOf(rect.width(),rect.height()))
        val bitmap = Bitmap.createBitmap((rect.width()*scale).roundToInt().coerceAtLeast(1),
            (rect.height()*scale).roundToInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        homeBusy = true
        try {
            PixelCopy.request(surface,bitmap,{ result ->
                homeBusy = false
                if (result == PixelCopy.SUCCESS && homeEngine?.get() === e && eligibleHome(e)) {
                    recentHome = bitmap
                    recentHomeAt = SystemClock.uptimeMillis()
                    recentHomeEngine = WeakReference(e)
                    reportHome("Home wallpaper PixelCopy SUCCESS")
                    Guard.run("$TAG.homeFrame", Unit) { onFrame(bitmap) }
                } else {
                    reportHome("Home wallpaper copy unavailable: result=$result")
                    bitmap.recycle()
                }
            },main)
        } catch (t: Throwable) {
            homeBusy = false
            bitmap.recycle()
            HookEnv.log("Home wallpaper copy refused",t)
        }
    }

    /** Borrow the latest successful wallpaper-only copy, not a screen image.
     * Caller must not recycle a borrowed frame. Reject old/user-switched engines.
     */
    fun recentBitmap(forCover: Boolean = false, idleLens: Boolean = false): Bitmap? {
        if (forCover && !recentIsCover) return null
        val e = engine?.get() ?: return null
        if (!WallpaperPolicy.usableFrame(SystemClock.uptimeMillis() - recentAt,
                recentEngine?.get() === e && eligible(e), idleLens && !forCover)) return null
        return recent?.takeUnless { it.isRecycled }
    }

    /** Independent texture cadence: up to ~21Hz, one in flight, bounded dimensions. */
    fun request(intervalMs: Long = 80L, cover: Boolean = false, onFrame: (Bitmap) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper() || busy) return
        val now = SystemClock.uptimeMillis()
        if (now < nextRequest) return
        nextRequest = now + intervalMs.coerceIn(48L, 120L)
        val e = engine?.get()
        val requestEpoch = lockEpoch
        if (e == null || !eligible(e)) { report("No eligible local lock wallpaper surface"); return }
        val holder = e.call("getSurfaceHolder") as? SurfaceHolder ?: return
        val surface = holder.surface ?: return
        if (!surface.isValid) return
        val rect = holder.surfaceFrame
        if (rect.width() <= 0 || rect.height() <= 0) return
        // Gesture callers may request a frame every 80 ms. Only the
        // infrequent launcher snapshot opts in to a high resolution.
        val scale = WallpaperPolicy.scale(rect.width(), rect.height(), cover)
        val w = (rect.width() * scale).roundToInt().coerceAtLeast(1)
        val h = (rect.height() * scale).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        busy = true
        try {
            PixelCopy.request(surface, bitmap, copied@{ result ->
                busy = false
                if (requestEpoch != lockEpoch) { bitmap.recycle(); return@copied }
                if (result == PixelCopy.SUCCESS && engine?.get() === e && eligible(e)) {
                    recentIsCover = cover
                    recent = bitmap
                    recentAt = SystemClock.uptimeMillis()
                    recentEngine = WeakReference(e)
                    report("Live lock wallpaper PixelCopy SUCCESS")
                    Guard.run("$TAG.lockFrame", Unit) { onFrame(bitmap) }
                } else {
                    report("Wallpaper copy unavailable: result=$result")
                    bitmap.recycle()
                    nextRequest = SystemClock.uptimeMillis() + 500L
                }
            }, main)
        } catch (t: Throwable) {
            busy = false
            bitmap.recycle()
            nextRequest = now + 500L
            report("Wallpaper copy refused: ${t.javaClass.simpleName}")
        }
    }
}
