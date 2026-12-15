package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame
import android.view.WindowManager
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
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.hookAllAfter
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
    private var observedId=Int.MIN_VALUE
    private var previewFrame:Bitmap?=null
    private var previewUser=-1
    private var previewIsSurface=false
    fun preview():Bitmap? {
        val current=ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return null
        return previewFrame?.takeIf { enabled() && previewUser==current && !it.isRecycled }
    }
    // Wallpaper-only texture, including when notifications are enabled
    // independently of the Home slide.
    fun opticalFrame(v:View):BackdropFrame? {
        val bitmap=preview() ?: return null
        if(v.display?.displayId!=0)return null
        val bounds=v.context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds ?: return null
        if(bounds.isEmpty || bounds.width()>=bounds.height())return null
        return BackdropFrame(bitmap,Rect(bounds),bitmap.width.toFloat()/bounds.width())
    }
    private fun enabled() = GlassConfig.enabled && (ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false) ||
        ModulePrefs.boolean(PrefKeys.IOS_NOTIFICATION_CENTER,false))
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
                epoch++; lastId=Int.MIN_VALUE;lastAt=-100000L;wasLocked=false;observedId=Int.MIN_VALUE;previewFrame=null;previewUser=-1
                val ctx=HostApplication.get()
                if(ctx!=null) worker.execute { runCatching {
                    ctx.contentResolver.call(PrefsContract.BASE_URI,"publish_cover_wallpaper",null,null)
                } }
            }
        } }
        val hooks=HookEnv.findClass("com.android.systemui.shade.NotificationPanelViewController")
            .hookAllAfter("onBarStateChanged") {chain,_ ->
                if((chain.args.firstOrNull() as? Number)?.toInt()==1 && enabled()) {
                    main.postDelayed({Guard.run(TAG,Unit) {refresh()}},250L)
                    main.postDelayed({Guard.run(TAG,Unit) {refresh()}},1000L)
                }
            }
        if (enabled()) main.post(tick)
        return 1+hooks
    }
    private fun refresh() {
        val ctx=HostApplication.get() ?: return
        val who=ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return
        if(ctx.call("getUserId")!=who) return
        if(lastUser!=who) { epoch++;lastUser=who;lastId=Int.MIN_VALUE;lastAt=-100000L;wasLocked=false;observedId=Int.MIN_VALUE;previewFrame=null;previewUser=-1 }
        if(busy) return
        val km=ctx.getSystemService(KeyguardManager::class.java) ?: return
        val locked=km.isKeyguardLocked && !DozeTracker.isDozing
        val justLocked=locked && !wasLocked
        wasLocked=locked
        val wm=WallpaperManager.getInstance(ctx)
        val id=runCatching { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
        if(id!=observedId) {
            observedId=id;previewFrame=null;previewUser=-1;previewIsSurface=false;lastId=Int.MIN_VALUE;lastAt=-100000L
            // Discard stale bridge content when the selected wallpaper changes.
            worker.execute { runCatching {ctx.contentResolver.call(PrefsContract.BASE_URI,"publish_cover_wallpaper",null,null)} }
        }
        val now=SystemClock.uptimeMillis()
        // Keep a frozen wallpaper-only surface image after unlocking.
        // Do not replace it with a different static crop on a periodic tick.
        if(!locked && previewIsSurface && previewUser==who && previewFrame!=null && lastId==id)return
        if(!justLocked && id==lastId && now-lastAt<10000L) return
        if(!justLocked && now-lastAt<1000L) return
        lastAt=now
        // Prefer verified current lock-wallpaper surface. The static source
        // is wallpaper pixels only; no system window is ever drawn here.
        if(locked) {
            WallpaperSurfaceSource.recentBitmap()?.let { bitmap -> publish(ctx,bitmap,id,who,surface=true);return }
            WallpaperSurfaceSource.request(80L) { bitmap ->
                if(enabled() && ActivityManager::class.java.callStatic("getCurrentUser")==who && !busy)
                    publish(ctx,bitmap,id,who,surface=true)
            }
            // Do not mark busy with a competing file decode before the
            // asynchronous PixelCopy callback can deliver the lock surface.
            // Let the asynchronous wallpaper-only surface request finish.
            // If no eligible surface exists, the regular file fallback below
            // is still available on the next unlocked tick.
            return
        }
        val cached=if(LockWallpaperTracker.sourceUser==who && LockWallpaperTracker.sourceWallpaperId==id) LockWallpaperTracker.source else null
        if(cached!=null && !cached.isRecycled) {
            publish(ctx,cached,id,who,LockWallpaperTracker.placement,LockWallpaperTracker.scale)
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
                    while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>2400) opts.inSampleSize*=2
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
    private fun publish(ctx:android.content.Context,bitmap:Bitmap,id:Int,who:Int,
        placement:RectF?=null,zoom:Float=1f,surface:Boolean=false) {
        if(busy || bitmap.isRecycled || !enabled() || observedId!=id) return
        val bounds=ctx.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds ?: return
        if(bounds.width()<=0 || bounds.height()<=0) return
        // Compose the wallpaper at the physical display aspect ratio first.
        // The launcher and the app shade then share this exact same crop.
        val ratio=minOf(1f,2400f/maxOf(bounds.width(),bounds.height()))
        val outW=(bounds.width()*ratio).toInt().coerceAtLeast(1)
        val outH=(bounds.height()*ratio).toInt().coerceAtLeast(1)
        val copy=Bitmap.createBitmap(outW,outH,Bitmap.Config.ARGB_8888)
        val target=RectF(0f,0f,bounds.width().toFloat(),bounds.height().toFloat())
        val source=placement?.let { RectF(it).apply {
            offset(-bounds.left.toFloat(),-bounds.top.toFloat())
            val z=zoom.takeIf {it.isFinite() && it in 1f..2f} ?: 1f
            val cx=target.centerX();val cy=target.centerY()
            set(cx+(left-cx)*z,cy+(top-cy)*z,cx+(right-cx)*z,cy+(bottom-cy)*z)
        } }?.takeIf {it.contains(target)}
        val dest=source ?: run {
            val scale=maxOf(target.width()/bitmap.width,target.height()/bitmap.height)
            val w=bitmap.width*scale;val h=bitmap.height*scale
            RectF((target.width()-w)*.5f,(target.height()-h)*.5f,
                (target.width()+w)*.5f,(target.height()+h)*.5f)
        }
        val canvas=Canvas(copy)
        canvas.scale(outW/target.width(),outH/target.height())
        val software=if(bitmap.config==Bitmap.Config.HARDWARE)
            bitmap.copy(Bitmap.Config.ARGB_8888,false) ?: return else bitmap
        try {canvas.drawBitmap(software,null,dest,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))}
        finally {if(software!==bitmap)software.recycle()}
        previewFrame=copy;previewUser=who;previewIsSurface=surface
        busy=true
        val token=epoch
        worker.execute {
            val bytes=try {
                ByteArrayOutputStream().use { out ->
                    copy.compress(Bitmap.CompressFormat.JPEG,96,out)
                    if(out.size()>720000) {
                        // Prefer retaining color detail over a hard low-quality
                        // compression pass; lower resolution only as necessary.
                        val small=Bitmap.createScaledBitmap(copy,(copy.width*.78f).toInt().coerceAtLeast(1),
                            (copy.height*.78f).toInt().coerceAtLeast(1),true)
                        try {
                            out.reset();small.compress(Bitmap.CompressFormat.JPEG,90,out)
                            if(out.size()>720000) {out.reset();small.compress(Bitmap.CompressFormat.JPEG,86,out)}
                        } finally {if(small!==copy)small.recycle()}
                    }
                    out.toByteArray().takeIf { it.size in 1..720000 }
                }
            } catch (_:Throwable) { null } // borrowed by the in-app renderer; never recycle during display
            main.post {
                busy=false
                if(bytes==null || token!=epoch || observedId!=id || !enabled() || ActivityManager::class.java.callStatic("getCurrentUser")!=who) return@post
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
