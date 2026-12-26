package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.WallpaperManager
import com.backbar.crystal.xposed.hook.openHostWallpaper
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.util.Log
import com.backbar.crystal.xposed.glass.ClockBlur
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * Optional static wallpaper asset, in memory only, scoped to the current
 * user and currently visible native PIN screen. No display/surface capture,
 * secure-window reads, credential access, files written or network calls.
 */
internal object PinWallpaperSource {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it,"PinGlassWallpaper").apply { isDaemon=true } }
    private var root: WeakReference<View>? = null
    private var bitmap: Bitmap? = null
    private var blurredBitmap: Bitmap? = null
    private var listening = false
    private var generation = 0L
    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { end(v) }
    }
    var session = 0L
        private set
    var openedAt = 0L
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { clear() }
    }

    fun begin(view: View, restart: Boolean = false) {
        if (Looper.myLooper()!=Looper.getMainLooper() || !view.isShown ||
            !view.isAttachedToWindow || DozeTracker.isDozing || !GlassConfig.enabled) return
        if (root?.get() === view) {
            // Native appear animation may arrive after layout. Restart only
            // the motion clock, not the already loaded wallpaper sample.
            if(restart) { openedAt=SystemClock.uptimeMillis(); session++; invalidateTree(view) }
            return
        }
        clear()
        root=WeakReference(view)
        view.addOnAttachStateChangeListener(detachListener)
        openedAt=SystemClock.uptimeMillis()
        session++
        val context=view.context.applicationContext ?: view.context
        // Never assume a SystemUI context belongs to a secondary active user.
        val user=context.call("getUserId") as? Int ?: run { Log.i("LiquidBarPinMaterial","Wallpaper user unavailable"); return }
        if (ActivityManager::class.java.callStatic("getCurrentUser") as? Int != user) {
            Log.i("LiquidBarPinMaterial","Wallpaper user mismatch; stock preserved"); return
        }
        if (!listening) {
            listening=runCatching {
                val filter=IntentFilter().apply {
                    addAction("android.intent.action.USER_SWITCHED")
                    addAction(Intent.ACTION_WALLPAPER_CHANGED)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
                context.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED)
                true
            }.getOrDefault(false)
        }
        if (!listening) { Log.i("LiquidBarPinMaterial","Wallpaper lifecycle observer unavailable"); return }
        val request=++generation
        val screenWidth=view.rootView.width.coerceAtLeast(view.width).toFloat().coerceAtLeast(1f)
        val screenHeight=view.rootView.height.coerceAtLeast(view.height).toFloat().coerceAtLeast(1f)
        val blurPx=24f*view.resources.displayMetrics.density
        worker.execute {
            val image=runCatching {
                if (ActivityManager::class.java.callStatic("getCurrentUser") as? Int != user) return@runCatching null
                // A user explicitly selected this image in LiquidBar. The
                // provider is read-only and limited to same-user SystemUI.
                val selected=runCatching {
                    context.contentResolver.openFileDescriptor(PrefsContract.PIN_WALLPAPER_URI,"r")?.use {
                        BitmapFactory.decodeFileDescriptor(it.fileDescriptor)
                    }
                }.onFailure {
                    Log.i("LiquidBarPinMaterial","Selected wallpaper unavailable: "+it.javaClass.simpleName)
                }.getOrNull()
                if(selected!=null) {
                    Log.i("LiquidBarPinMaterial","Using user-selected static wallpaper")
                    return@runCatching selected
                }
                val manager=WallpaperManager.getInstance(context)
                val which=if(manager.getWallpaperId(WallpaperManager.FLAG_LOCK)>0)
                    WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
                if(manager.getWallpaperId(which)<=0 || manager.getWallpaperInfo(which)!=null)
                    return@runCatching null
                manager.openHostWallpaper(which)?.use { file ->
                    val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    BitmapFactory.decodeFileDescriptor(file.fileDescriptor,null,options)
                    if (options.outWidth<=0 || options.outHeight<=0) return@use null
                    options.inSampleSize=1
                    while (maxOf(options.outWidth,options.outHeight)/(options.inSampleSize*2)>=1080)
                        options.inSampleSize*=2
                    options.inJustDecodeBounds=false
                    BitmapFactory.decodeFileDescriptor(file.fileDescriptor,null,options)
                }
            }.onFailure {
                Log.i("LiquidBarPinMaterial","Automatic wallpaper unavailable: "+it.javaClass.simpleName)
            }.getOrNull()
            // Preblur once on the worker, not during individual key draws.
            // ClockBlur expects three-pass blur magnitude, so supply 3x sigma.
            val soft=image?.let { original -> runCatching {
                val cover=maxOf(screenWidth, screenHeight*original.width/original.height)
                ClockBlur.apply(original,blurPx*3f,cover)
            }.getOrNull() }
            main.post {
                val current=root?.get()
                if (generation!=request || current==null || !current.isShown ||
                    !current.isAttachedToWindow || DozeTracker.isDozing ||
                    ActivityManager::class.java.callStatic("getCurrentUser") as? Int != user) return@post
                bitmap=image
                blurredBitmap=soft
                if(soft!=null) { openedAt=SystemClock.uptimeMillis(); session++ }
                Log.i("LiquidBarPinMaterial", if (soft!=null) "Wallpaper material ready" else "Wallpaper material unavailable; preserving native background")
                invalidateTree(current)
            }
        }
    }

    private fun invalidateTree(view: View) {
        view.invalidate()
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) invalidateTree(view.getChildAt(i))
    }

    fun image(view: View): Bitmap? =
        bitmap?.takeIf { root?.get() === view && view.isShown && !it.isRecycled }

    fun blurred(view: View): Bitmap? =
        blurredBitmap?.takeIf { root?.get() === view && view.isShown && !it.isRecycled }

    fun end(view: View) {
        if (root?.get() === view) clear()
    }

    fun clear() {
        generation++
        val old=root?.get()
        root=null
        old?.removeOnAttachStateChangeListener(detachListener)
        bitmap=null
        blurredBitmap=null
        LockscreenCrystalSurfaces.releasePinMaterials()
        old?.let(::invalidateTree)
    }
}
