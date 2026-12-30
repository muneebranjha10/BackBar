package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import java.lang.ref.WeakReference
internal object LockWallpaperFrames {
    private const val TAG = "LockWallpaperFrames"
    private val main = Handler(Looper.getMainLooper())
    private val xy = IntArray(2)
    private var lockFrameTime = -1L
    private var cachedUser = -1
    private var cachedRoot = WeakReference<View>(null)
    private var cachedFrame: BackdropFrame? = null
    private var cachedTint: Int? = null
    private var liveBitmap = WeakReference<android.graphics.Bitmap>(null)
    fun live(frame: BackdropFrame) = liveBitmap.get() === frame.bitmap
    private var samplePending = false
    private var sampleEpoch = 0L
    private var lastDemand = -1L
    private var nextSample = 0L
    private var sampleRoot = WeakReference<View>(null)
    private var sampleUser = -1
    private var continuous = false

    fun colorFor(view: View): Int? =
        if (cachedRoot.get() === view.rootView && lockFrameTime == view.drawingTime &&
            cachedUser == view.context.call("getUserId") && !DozeTracker.isDozing) cachedTint else null

    private fun stopSampling() {
        cancelSample()
        sampleRoot.clear()
        sampleUser = -1
        sampleEpoch++
        nextSample = 0L
        lastDemand = -1L
    }

    fun forgetWallpaper() {
        cachedFrame = null
        cachedRoot.clear()
        lockFrameTime = -1L
        cachedTint = null
        liveBitmap.clear()
        stopSampling()
    }

    fun lockFrame(v: View): BackdropFrame? {
        LockGlassAsset.watch(v.context)
        val root = v.rootView
        if (root.width <= 0 || root.height <= root.width || DozeTracker.isDozing ||
            !GlassConfig.enabled || !root.isAttachedToWindow || !root.isShown ||
            root.display?.displayId != 0 || root.display?.state != android.view.Display.STATE_ON) return null
        val user = v.context.call("getUserId") as? Int ?: android.os.Process.myUserHandle().call("getIdentifier") as? Int ?: return null
        if (user < 0) return null
        val time = v.drawingTime
        if (time > 0 && lockFrameTime == time && cachedUser == user && cachedRoot.get() === root)
            return cachedFrame
        if (ActivityManager::class.java.callStatic("getCurrentUser") != user) return null
        lockFrameTime = time
        cachedUser = user
        if (cachedRoot.get() !== root) cachedRoot = WeakReference(root)
        cachedFrame = null
        cachedTint = null
        val remote = LockGlassAsset.remotePackage(user) != null
        val moving = remote || WallpaperSurfaceSource.animatedLock()
        val tracked = if (moving) trackedFrame(root,user) else null
        val recent = if (remote) {
            SamsungLockWallpaper.latest(user)?.let {
                root.getLocationOnScreen(xy)
                BackdropFrame.cover(it,xy[0],xy[1],root.width,root.height,android.os.SystemClock.uptimeMillis())
            }
        } else if (moving) recentFrame(root) else null
        val frame = LockGlassAsset.resolve(root,user,tracked,recent,moving)
        if (moving && LiveGlassPolicy.refresh(LockGlassAsset.picked(user),moving,frame == null,v.isShown)) {
            demand(root,user,moving)
        } else if (samplePending) stopSampling()
        // Never keep a stale video frame when its source has gone away.
        cachedFrame = frame
        if (moving && recent != null && frame === recent) liveBitmap = WeakReference(recent.bitmap)
        else liveBitmap.clear()
        if (cachedFrame == null) cachedTint = LockGlassAsset.lockColor(root)
        return cachedFrame
    }

    // Only actual draws create demand. Multiple keys share a single
    // request. Stop even on an attached root if drawing has ceased.
    private fun demand(root: View, user: Int, moving: Boolean) {
        if (sampleRoot.get() !== root || user != sampleUser) {
            stopSampling()
            sampleRoot = WeakReference(root)
            sampleUser = user
        }
        continuous = moving
        lastDemand = android.os.SystemClock.uptimeMillis()
        if (!samplePending) scheduleSample(maxOf(nextSample,lastDemand))
    }

    private fun cancelSample() {
        main.removeCallbacks(sample)
        samplePending = false
    }

    private fun scheduleSample(at: Long) {
        samplePending = true
        main.postAtTime(sample,at)
    }

    private fun validSample(root: View, user: Int) =
        LiveGlassPolicy.active(root.display?.state == android.view.Display.STATE_ON,
            DozeTracker.isDozing,LockGlassAsset.allowed(),
            root.display?.displayId == 0 && root.isAttachedToWindow && root.isShown &&
                root.windowVisibility == View.VISIBLE && !LockGlassAsset.picked(user),
            android.os.SystemClock.uptimeMillis() - lastDemand, user,
            ActivityManager::class.java.callStatic("getCurrentUser") as? Int)

    private val sample = Runnable {
        samplePending = false
        Guard.run("$TAG.wallpaper",Unit) {
            val root = sampleRoot.get() ?: return@run
            val user = sampleUser
            if (!validSample(root,user)) { stopSampling(); return@run }
            val request = sampleEpoch
            val now = android.os.SystemClock.uptimeMillis()
            // If the source is missing, busy or denied, make a bounded retry
            // without having to spin the main thread or invalidate a window.
            nextSample = now + LiveGlassPolicy.RETRY
            scheduleSample(nextSample)
            val remote = LockGlassAsset.remotePackage(user) != null
            val ready: (android.graphics.Bitmap) -> Unit = ready@{
                if (sampleEpoch != request || !validSample(root,user)) return@ready
                cancelSample()
                nextSample = now + when {
                    remote -> LockFrost.PERIOD
                    continuous -> LiveGlassPolicy.PERIOD
                    else -> LiveGlassPolicy.RETRY
                }
                wallpaperReady()
            }
            if (remote) SamsungLockWallpaper.request(root.context,user,ready)
            else WallpaperSurfaceSource.request(LiveGlassPolicy.PERIOD - 12L,onFrame = ready)
        }
    }

    fun wallpaperReady() {
        lockFrameTime = -1L
        cachedFrame = null
        cachedTint = null
        if (DozeTracker.isDozing || !GlassConfig.enabled) return
        Guard.run("$TAG.frame", Unit) {
            PinKeyMotion.onLiveTexture()
            com.backbar.crystal.xposed.navbar.LockscreenHomeIndicator.textureChanged()
        }
    }

    // Some Samsung wallpaper engines supply an overscanned surface rather
    // than a bitmap at the exact display aspect ratio.
    private fun recentFrame(root: View, idleLens: Boolean = false): BackdropFrame? {
        val bitmap = WallpaperSurfaceSource.recentBitmap(idleLens = idleLens) ?: return null
        root.getLocationOnScreen(xy)
        return BackdropFrame.cover(bitmap,xy[0],xy[1],root.width,root.height,
            android.os.SystemClock.uptimeMillis())
    }

    internal fun trackedFrame(root: View, user: Int): BackdropFrame? {
        if (user != LockWallpaperTracker.sourceUser) return null
        val bitmap = LockWallpaperTracker.source ?: return null
        val placement = LockWallpaperTracker.placement ?: return null
        val zoom = LockWallpaperTracker.scale
        if (bitmap.isRecycled || placement.isEmpty || !zoom.isFinite() || zoom !in 1f..2f ||
            user != LockWallpaperTracker.sourceUser || bitmap !== LockWallpaperTracker.source) return null
        val cx = root.width / 2f
        val cy = root.height / 2f
        val mapped = Rect()
        RectF(cx + (placement.left - cx) * zoom, cy + (placement.top - cy) * zoom,
            cx + (placement.right - cx) * zoom, cy + (placement.bottom - cy) * zoom).roundOut(mapped)
        root.getLocationOnScreen(xy)
        if (!mapped.contains(0,0,root.width,root.height)) {
            // Some static engines report the unscaled crop, leaving the
            // bottom row and navigation pill outside the texture bounds.
            return BackdropFrame.cover(bitmap,xy[0],xy[1],root.width,root.height,0L)
        }
        mapped.offset(xy[0], xy[1])
        return BackdropFrame(bitmap, mapped, bitmap.width.toFloat() / mapped.width())
    }

}
