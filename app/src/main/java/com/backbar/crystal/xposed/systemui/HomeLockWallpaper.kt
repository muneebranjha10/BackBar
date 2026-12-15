package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HostApplication
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** Local, opt-in wallpaper-only bridge. Never samples the lock UI or credentials.
 * For live wallpapers a verified wallpaper surface frame is a still image,
 * not a promise of continuous live playback on the launcher.
 */
internal object HomeLockWallpaper {
    private const val TAG = "LiquidBarCoverWallpaper"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var busy = false
    private var epoch = 0
    private var lastId = Int.MIN_VALUE
    private var lastUser = -1
    private var lastAt = -100000L
    private var wasLocked = false
    private fun enabled() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)
    private val tick = object : Runnable {
        override fun run() {
            if (!enabled()) return
            Guard.run(TAG,Unit) { refresh() }
            main.postDelayed(this,1500L)
        }
    }
    fun install(): Int {
        ModulePrefs.addListener { main.post {
            main.removeCallbacks(tick)
            if (enabled()) main.post(tick) else {
                epoch++; lastId=Int.MIN_VALUE;lastAt=-100000L;wasLocked=false
                val ctx=HostApplication.get()
                if(ctx!=null) worker.execute { runCatching {
                    ctx.contentResolver.call(PrefsContract.BASE_URI,"publish_cover_wallpaper",null,null)
                } }
            }
        } }
        if (enabled()) main.post(tick)
        return 1
    }
    private fun refresh() {
        val ctx=HostApplication.get() ?: return
        val who=ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return
        if(ctx.call("getUserId")!=who) return
        if(lastUser!=who) { epoch++;lastUser=who;lastId=Int.MIN_VALUE;lastAt=-100000L;wasLocked=false }
        if(busy) return
        val km=ctx.getSystemService(KeyguardManager::class.java) ?: return
        val locked=km.isKeyguardLocked && !DozeTracker.isDozing
        val justLocked=locked && !wasLocked
        wasLocked=locked
        val wm=WallpaperManager.getInstance(ctx)
        val id=runCatching { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
        val now=SystemClock.uptimeMillis()
        if(!justLocked && id==lastId && now-lastAt<10000L) return
        if(now-lastAt<1500L) return
        lastAt=now
        // Prefer verified current lock-wallpaper surface. The static source
        // is wallpaper pixels only; no system window is ever drawn here.
        if(locked) {
            WallpaperSurfaceSource.recentBitmap()?.let { bitmap -> publish(ctx,bitmap,id,who);return }
            WallpaperSurfaceSource.request(80L) { bitmap ->
                if(enabled() && ActivityManager::class.java.callStatic("getCurrentUser")==who && !busy)
                    publish(ctx,bitmap,id,who)
            }
            // Do not mark busy with a competing file decode before the
            // asynchronous PixelCopy callback can deliver the lock surface.
            val cached=if(LockWallpaperTracker.sourceUser==who) LockWallpaperTracker.source else null
            if(cached==null) return
        }
        val cached=if(LockWallpaperTracker.sourceUser==who) LockWallpaperTracker.source else null
        if(cached!=null && !cached.isRecycled) {
            publish(ctx,cached,id,who)
            return
        }
        if(id<=0) { Log.i(TAG,"Lock wallpaper requires a valid surface frame");return }
        busy=true
        val token=epoch
        worker.execute {
            val bitmap=runCatching {
                // This is the standard, permitted wallpaper API. Refusal
                // means unavailable; never substitute a screenshot.
                wm.getWallpaperFile(WallpaperManager.FLAG_LOCK)?.use { fd ->
                    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,opts)
                    if(opts.outWidth<=0 || opts.outHeight<=0) return@use null
                    opts.inSampleSize=1
                    while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>1440) opts.inSampleSize*=2
                    opts.inJustDecodeBounds=false
                    opts.inPreferredConfig=Bitmap.Config.ARGB_8888
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,opts)
                }
            }.getOrNull()
            main.post {
                busy=false
                if(token!=epoch || !enabled() || ActivityManager::class.java.callStatic("getCurrentUser")!=who) {
                    bitmap?.recycle(); return@post
                }
                if(bitmap!=null) { publish(ctx,bitmap,id,who); bitmap.recycle() }
                else Log.i(TAG,"Lock wallpaper not yet available")
            }
        }
    }
    private fun publish(ctx:android.content.Context,bitmap:Bitmap,id:Int,who:Int) {
        if(busy || bitmap.isRecycled || !enabled()) return
        val ratio=minOf(1f,1080f/maxOf(bitmap.width,bitmap.height))
        val scaled=Bitmap.createScaledBitmap(bitmap,(bitmap.width*ratio).toInt().coerceAtLeast(1),
            (bitmap.height*ratio).toInt().coerceAtLeast(1),true)
        val copy=scaled.copy(Bitmap.Config.ARGB_8888,false)
        if(scaled!==bitmap) scaled.recycle()
        if(copy==null) return
        busy=true
        val token=epoch
        worker.execute {
            val bytes=try {
                ByteArrayOutputStream().use { out ->
                    copy.compress(Bitmap.CompressFormat.JPEG,85,out)
                    if(out.size()>320000) { out.reset();copy.compress(Bitmap.CompressFormat.JPEG,65,out) }
                    out.toByteArray().takeIf { it.size in 1..320000 }
                }
            } catch (_:Throwable) { null } finally { copy.recycle() }
            main.post {
                busy=false
                if(bytes==null || token!=epoch || !enabled() || ActivityManager::class.java.callStatic("getCurrentUser")!=who) return@post
                worker.execute {
                    val ok=runCatching {
                        ctx.contentResolver.call(PrefsContract.BASE_URI,"publish_cover_wallpaper",null,Bundle().apply {
                            putByteArray("jpeg",bytes);putInt("wallpaperId",id)
                        })?.getBoolean("ok")==true
                    }.getOrDefault(false)
                    main.post { if(ok && token==epoch) { lastId=id;Log.i(TAG,"Native lock wallpaper ready") } }
                }
            }
        }
    }
}
