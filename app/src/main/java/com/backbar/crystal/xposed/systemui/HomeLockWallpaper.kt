package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WallpaperManager
import com.backbar.crystal.xposed.hook.openHostWallpaper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.WindowManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HostApplication
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.hookAllAfter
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
    fun preview(user: Int? = null): Bitmap? {
        val current=ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return null
        return previewFrame?.takeIf { enabled() && (user == null || user == current) && previewUser == current && !it.isRecycled }
    }
    // The launcher accepts JPEGs only while the slide is enabled. Notification
    // cards borrow local textures and must never start the launcher bridge.
    private fun enabled() = GlassConfig.enabled && GlassConfig.homeCoverGlass
    private var running = false
    fun updateEnabled() {
        main.post {
            val next = enabled()
            if (running == next && (!next || main.hasCallbacks(tick))) return@post
            running = next
            main.removeCallbacks(tick)
            if (running) {
                main.post(tick)
                return@post
            }
            epoch++
            resetPreview()
            val ctx = HostApplication.get() ?: return@post
            worker.execute { runCatching {
                ctx.contentResolver.call(PrefsContract.BASE_URI, "publish_cover_wallpaper", null, null)
            } }
        }
    }
    private fun resetPreview() {
        lastId = Int.MIN_VALUE
        lastAt = -100000L
        wasLocked = false
        observedId = Int.MIN_VALUE
        previewFrame = null
        previewUser = -1
        previewIsSurface = false
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!enabled()) return
            Guard.run(TAG,Unit) { refresh() }
            main.postDelayed(this,1500L)
        }
    }
    fun install(): Int {
        val hooks=HookEnv.findClass("com.android.systemui.shade.NotificationPanelViewController")
            .hookAllAfter("onBarStateChanged") {chain,_ ->
                if((chain.args.firstOrNull() as? Number)?.toInt()==1 && enabled()) {
                    main.postDelayed({Guard.run(TAG,Unit) {refresh()}},250L)
                    main.postDelayed({Guard.run(TAG,Unit) {refresh()}},1000L)
                }
            }
        updateEnabled()
        return 1+hooks
    }
    private fun refresh() {
        if (!enabled() || DozeTracker.isDozing) return
        val ctx=HostApplication.get() ?: return
        val who=ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return
        if(ctx.call("getUserId")!=who) return
        if(lastUser!=who) { epoch++; lastUser=who; resetPreview() }
        if(busy) return
        val km=ctx.getSystemService(KeyguardManager::class.java) ?: return
        val locked=km.isKeyguardLocked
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
        val frozen = !locked && previewIsSurface && previewUser == who && previewFrame != null && lastId == id
        if (!WallpaperPolicy.refreshDue(justLocked, now - lastAt, previewFrame != null, frozen,
                publishedStatic = !locked && !previewIsSurface && id > 0 && lastId == id && previewUser == who)) return
        lastAt=now
        // Prefer verified current lock-wallpaper surface. The static source
        // is wallpaper pixels only; no system window is ever drawn here.
        if(locked) {
            WallpaperSurfaceSource.recentBitmap(forCover = true)?.let { bitmap -> publish(ctx,bitmap,id,who,surface=true);return }
            val token = epoch
            WallpaperSurfaceSource.request(80L, cover = true) { bitmap ->
                Guard.run("$TAG.surface", Unit) {
                    if(token==epoch && enabled() && !DozeTracker.isDozing &&
                        ActivityManager::class.java.callStatic("getCurrentUser")==who && !busy)
                        publish(ctx,bitmap,id,who,surface=true)
                }
            }
            // A file decode must not race a pending lock-surface request.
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
                wm.openHostWallpaper(WallpaperManager.FLAG_LOCK)?.use { fd ->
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
                if(bitmap!=null) {
                    Guard.run("$TAG.file", Unit) { publish(ctx,bitmap,id,who,owned=true) }
                }
                else Log.i(TAG,"Lock wallpaper not yet available")
            }
        }
    }
    private fun publish(ctx: android.content.Context, bitmap: Bitmap, id: Int, who: Int,
                        placement: RectF? = null, zoom: Float = 1f, surface: Boolean = false,
                        owned: Boolean = false) {
        val bounds = ctx.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
        if (busy || bitmap.isRecycled || !enabled() || DozeTracker.isDozing || observedId != id ||
            bounds == null || bounds.isEmpty) {
            if (owned) bitmap.recycle()
            return
        }
        busy = true
        val token = epoch
        worker.execute {
            // Compositing a full-resolution bitmap (including hardware readback)
            // and encoding it both belong off the SystemUI main thread.
            val copy = try {
                Guard.run("$TAG.compose", null as Bitmap?) { compose(bitmap, bounds, placement, zoom) }
            } finally {
                if (owned) bitmap.recycle()
            }
            val bytes = copy?.let(::encode)
            main.post {
                busy = false
                if (copy == null || token != epoch || observedId != id || !enabled() ||
                    ActivityManager::class.java.callStatic("getCurrentUser") != who) {
                    copy?.recycle()
                    return@post
                }
                // Once shared with the renderer this bitmap must never be recycled here.
                previewFrame = copy
                previewUser = who
                previewIsSurface = surface
                AppShadeCover.refresh()
                if (GlassConfig.iosNotificationCenter) IosNotificationCards.refresh()
                if (bytes == null) return@post
                worker.execute {
                    val ok = runCatching {
                        ctx.contentResolver.call(PrefsContract.BASE_URI, "publish_cover_wallpaper", null, Bundle().apply {
                            putByteArray("jpeg", bytes)
                            putInt("wallpaperId", id)
                        })?.getBoolean("ok") == true
                    }.getOrDefault(false)
                    main.post {
                        if (ok && token == epoch && observedId == id && enabled()) {
                            lastId = id
                            Log.i(TAG, "Native lock wallpaper ready")
                        }
                    }
                }
            }
        }
    }

    private fun compose(bitmap: Bitmap, bounds: Rect, placement: RectF?, zoom: Float): Bitmap? {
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
            bitmap.copy(Bitmap.Config.ARGB_8888,false) ?: return null else bitmap
        try {canvas.drawBitmap(software,null,dest,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))}
        finally {if(software!==bitmap)software.recycle()}
        return copy
    }

    private fun encode(copy: Bitmap): ByteArray? {
        return try {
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
                if (out.size() in 1..720000) out.toByteArray() else null
            }
        } catch (_: Throwable) { null }
    }
}
