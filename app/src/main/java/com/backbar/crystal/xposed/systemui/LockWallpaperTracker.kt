package com.backbar.crystal.xposed.systemui

import android.app.WallpaperManager
import android.app.ActivityManager
import com.backbar.crystal.xposed.hook.callStatic
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.WindowManager
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import java.lang.ref.WeakReference
import kotlin.math.max
import kotlin.math.roundToInt

internal object LockWallpaperTracker {

    private const val CANVAS_ENGINE = "${SystemUiModule.PACKAGE}.wallpapers.ImageWallpaper\$CanvasEngine"
    private const val BASE_ENGINE = "android.service.wallpaper.WallpaperService\$Engine"
    private const val MAX_SCALE_RES = "config_wallpaperMaxScale"
    private const val MAX_SANE_SCALE = 2f
    private const val CENTER = 0.5f
    private const val SAMPLE_SIZE = 720

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var engine: WeakReference<Any>? = null
    private var listener: (() -> Unit)? = null
    private var lastBitmap: WeakReference<Bitmap>? = null
    private var lastPlacement: RectF? = null
    private var lastUser = -1

    @Volatile
    var source: Bitmap? = null
        private set

    @Volatile
    var placement: RectF? = null
        private set

    @Volatile
    var scale = 1f
        private set

    @Volatile
    var sourceUser = -1
        private set

    @Volatile
    var sourceWallpaperId = Int.MIN_VALUE
        private set

    @Volatile
    var generation = 0
        private set

    fun install(onChanged: () -> Unit): Int {
        listener = onChanged
        var hooks = 0
        for (engineType in listOf(CANVAS_ENGINE,CANVAS_ENGINE.replace("CanvasEngine","IntegratedEngine"))) {
            val type = HookEnv.findClass(engineType)
            hooks += type.hookAllAfter("drawFrameOnCanvas") { chain, _ ->
                val current = chain.thisObject ?: return@hookAllAfter
                // Samsung CanvasEngine.drawFrameOnCanvas(int, long, Rect, Bitmap, float, int).
                // AOSP variants may put the Bitmap first; discover by type, not index.
                val bitmap = chain.args.filterIsInstance<Bitmap>().singleOrNull() ?: return@hookAllAfter
                if (bitmap.isRecycled || !isLock(current)) return@hookAllAfter
                capture(current, bitmap)
            }
            hooks += type.hookAllAfter("onDestroy") { chain, _ ->
                val current = chain.thisObject ?: return@hookAllAfter
                if (engine?.get() !== current) return@hookAllAfter
                engine = null
                sourceUser = -1
                source = null
                placement = null
                sourceWallpaperId = Int.MIN_VALUE
                generation++
                mainHandler.post { Guard.run(TAG_CHANGED, Unit) { listener?.invoke() } }
            }
        }
        // One UI 9 moved drawFrameOnCanvas into ImageEngine. Its callback owns
        // the actual WallpaperService.Engine with user, display and which flags.
        val image = HookEnv.findClass("com.android.systemui.wallpaper.engines.image.ImageEngine")
        hooks += image.hookAllAfter("drawFrameOnCanvas") { chain, _ ->
            val sub = chain.thisObject ?: return@hookAllAfter
            val outer = sub.field("mCallback")?.field("this\$1") ?: return@hookAllAfter
            val bitmap = chain.args.filterIsInstance<Bitmap>().singleOrNull() ?: return@hookAllAfter
            if (bitmap.isRecycled || outer.field("mSubEngine") !== sub ||
                outer.call("isPreview") == true || !isLock(outer)) return@hookAllAfter
            if (sub.call("getCurrentUserId") != ActivityManager::class.java.callStatic("getCurrentUser"))
                return@hookAllAfter
            Guard.run(TAG_CHANGED, Unit) { capture(outer, bitmap) }
        }
        hooks += HookEnv.findClass(BASE_ENGINE).hookAllAfter("setZoom") { chain, _ ->
            val current = chain.thisObject ?: return@hookAllAfter
            if (engine?.get() !== current) return@hookAllAfter
            updateScale(current)
        }
        return hooks
    }

    @Synchronized
    fun wallpaperChanged(context: Context) {
        val id = runCatching { WallpaperManager.getInstance(context)
            .getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrDefault(-1)
        val same = sourceUser >= 0 && ActivityManager::class.java.callStatic("getCurrentUser") == sourceUser
        if (WallpaperPolicy.keepTracker(sourceWallpaperId,id,same)) return
        sourceUser = -1
        source = null
        placement = null
        sourceWallpaperId = Int.MIN_VALUE
        lastBitmap = null
        generation++
    }

    @Synchronized
    private fun capture(engine: Any, bitmap: Bitmap) {
        val context = engine.call("getDisplayContext") as? Context ?: return
        if (runCatching { context.display.displayId }.getOrNull() != 0) return
        val user = engine.call("getMyUserId") as? Int ?: context.call("getUserId") as? Int ?: return
        if (ActivityManager::class.java.callStatic("getCurrentUser") != user) return
        val display = context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds ?: return
        if (display.isEmpty) return
        val next = placementOf(engine, context, display, bitmap.width, bitmap.height) ?: return
        if (this.engine?.get() !== engine) this.engine = WeakReference(engine)
        val wallpaperId = runCatching {
            val manager = WallpaperManager.getInstance(context)
            val lock = manager.getWallpaperId(WallpaperManager.FLAG_LOCK)
            val home = if (lock == -1) manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM) else -1
            if (lock == -1 && !manager.isSharedLockPhoto(lock,home)) null
            else WallpaperPolicy.sourceId(lock,home)
        }.getOrNull() ?: Int.MIN_VALUE
        if (lastBitmap?.get() === bitmap && lastPlacement == next && lastUser == user && sourceWallpaperId==wallpaperId && source != null) {
            updateScale(engine)
            return
        }
        val ratio = SAMPLE_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height)
        val copy = if (ratio < 1f) {
            Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * ratio).roundToInt()), max(1, (bitmap.height * ratio).roundToInt()), true)
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } ?: return
        lastBitmap = WeakReference(bitmap)
        lastPlacement = RectF(next)
        lastUser = user
        sourceUser = -1
        source = copy
        placement = next
        sourceWallpaperId=wallpaperId
        sourceUser = user
        generation++
        HookEnv.log("LockWallpaperTracker: wallpaper texture acquired ${copy.width}x${copy.height}")
        updateScale(engine)
        mainHandler.post { Guard.run(TAG_CHANGED, Unit) { listener?.invoke() } }
    }

    private fun updateScale(engine: Any) {
        val zoom = ((engine.call("getZoom") as? Float) ?: 0f).coerceIn(0f, 1f)
        val zoomsOut = engine.call("shouldZoomOutWallpaper") as? Boolean ?: true
        val next = if (zoomsOut) 1f + (maxScale() - 1f) * (1f - zoom) else 1f
        if (next == scale) return
        scale = next
        mainHandler.post { Guard.run(TAG_CHANGED, Unit) { listener?.invoke() } }
    }

    private fun isLock(engine: Any): Boolean {
        val flags = engine.call("getWallpaperFlags") as? Int ?: engine.call("getWhich") as? Int ?: return false
        if (flags and WallpaperManager.FLAG_LOCK != 0) return true
        if (flags and WallpaperManager.FLAG_SYSTEM == 0) return false
        val context = engine.call("getDisplayContext") as? Context ?: return false
        return runCatching {
            val manager = WallpaperManager.getInstance(context)
            manager.isSharedLockPhoto(manager.getWallpaperId(WallpaperManager.FLAG_LOCK),
                manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM))
        }.getOrDefault(false)
    }

    private fun placementOf(engine: Any, context: Context, display: Rect, width: Int, height: Int): RectF? {
        if (width <= 0 || height <= 0) return null
        val surface = (engine.field("mRelayoutResult")?.field("frames")?.field("frame") as? Rect)?.takeUnless { it.isEmpty }
            ?: (engine.field("mWinFrames")?.field("frame") as? Rect)?.takeUnless { it.isEmpty }
            ?: (engine.call("getSurfaceHolder") as? SurfaceHolder)?.surfaceFrame?.takeUnless { it.isEmpty }
            ?: return RectF(0f,0f,display.width().toFloat(),display.height().toFloat())
        val crop = cropOf(engine, context, display)
        val xOffset = ((engine.field("mPendingXOffset") as? Float) ?: CENTER).coerceIn(0f, 1f)
        val yOffset = ((engine.field("mPendingYOffset") as? Float) ?: CENTER).coerceIn(0f, 1f)
        val scaleX = surface.width().toFloat() / width
        val scaleY = surface.height().toFloat() / height
        val cropLeft = (crop?.left ?: 0) * scaleX
        val cropTop = (crop?.top ?: 0) * scaleY
        val cropWidth = crop?.let { it.width() * scaleX } ?: surface.width().toFloat()
        val cropHeight = crop?.let { it.height() * scaleY } ?: surface.height().toFloat()
        val spareX = cropWidth - display.width()
        val spareY = cropHeight - display.height()
        val left = surface.left - (cropLeft + (if (spareX > 0f) spareX * xOffset else 0f)).roundToInt()
        val top = surface.top - (cropTop + (if (spareY > 0f) spareY * yOffset else 0f)).roundToInt()
        return RectF(left.toFloat(), top.toFloat(), (left + surface.width()).toFloat(), (top + surface.height()).toFloat())
    }

    private fun cropOf(engine: Any, context: Context, display: Rect): Rect? {
        val flags = engine.call("getWallpaperFlags") as? Int ?: 0
        val which = if (flags and WallpaperManager.FLAG_SYSTEM != 0) WallpaperManager.FLAG_SYSTEM else WallpaperManager.FLAG_LOCK
        val manager = WallpaperManager.getInstance(context)
        val crops = runCatching {
            manager.call("getBitmapCrops", listOf(Point(display.width(), display.height())), which, false) as? List<*>
        }.getOrNull()
        return (crops?.firstOrNull() as? Rect)?.takeUnless { it.isEmpty }
    }

    private fun maxScale(): Float {
        val resources = Resources.getSystem()
        val id = resources.getIdentifier(MAX_SCALE_RES, "dimen", "android")
        if (id == 0) return 1f
        return runCatching { resources.getFloat(id) }.getOrNull()?.takeIf { it in 1f..MAX_SANE_SCALE } ?: 1f
    }
}

private const val TAG_CHANGED = "LockWallpaperTracker.changed"
