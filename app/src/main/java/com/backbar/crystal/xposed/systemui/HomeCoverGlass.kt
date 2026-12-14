package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * A home-only optical transition over the real, unlocked notification shade.
 * The native expansion owns the timing, touch, blur and contents.
 * No fake lock screen, credential interaction, launcher screenshot,
 * notification capture or forced expansion.
 */
internal object HomeCoverGlass {
    private const val TAG = "LiquidBarHomeCover"
    private const val PANEL = "com.android.systemui.shade.NotificationPanelViewController"
    private const val ROOT = "com.android.systemui.shade.NotificationShadeWindowView"
    private const val HOME = "com.sec.android.app.launcher"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var controller: WeakReference<Any>? = null
    private var rootRef: WeakReference<View>? = null
    private var edge: Edge? = null
    private var active = false
    private var tried = false
    private var epoch = 0
    private var user = -1
    private var lastRequest = -1000L
    private var live = false

    private fun enabled() = GlassConfig.enabled &&
        ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)

    fun install(): Int {
        val type = HookEnv.findClass(PANEL)
        var hooks = type.hookAllAfter("setExpandedHeightInternal") { chain,_ ->
            val p = chain.thisObject ?: return@hookAllAfter
            if (Looper.myLooper() == Looper.getMainLooper())
                Guard.run(TAG,Unit) { update(p) }
        }
        hooks += type.hookAllAfter("onBarStateChanged") { _,_ -> reset() }
        hooks += type.hookAllAfter("setBouncerShowing") { chain,_ ->
            if (chain.thisObject.field("mBouncerShowing") == true) reset()
        }
        DozeTracker.addListener { if (DozeTracker.isDozing) main.post { reset() } }
        Log.i(TAG,"Installed native expansion hooks=$hooks")
        return hooks
    }

    private fun currentUser(): Int? =
        ActivityManager::class.java.callStatic("getCurrentUser") as? Int

    private fun isHome(v: View): Boolean {
        val manager = v.context.getSystemService(ActivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val top = runCatching { manager.getRunningTasks(1).firstOrNull()?.topActivity?.packageName }.getOrNull()
        return top == HOME
    }

    private fun update(p: Any) {
        val f = (p.field("mExpandedFraction") as? Float)?.takeIf { it.isFinite() } ?: run { reset(); return }
        val v = p.field("mView") as? View ?: run { reset(); return }
        val km = v.context.getSystemService(KeyguardManager::class.java) ?: run { reset(); return }
        val state = p.field("mKeyguardStateController")
        val unlocked = p.field("mBarState") == 0 && state.field("mShowing") == false &&
            p.field("mBouncerShowing") == false && p.field("mDozing") == false &&
            !DozeTracker.isDozing && !km.isKeyguardLocked
        val who = currentUser()
        if (!enabled() || !unlocked || who == null || v.context.call("getUserId") != who ||
            p.field("mExpandingFromHeadsUp") == true ||
            p.field("mQsController").call("getExpanded") == true) { reset(); return }
        if (f <= .001f) { reset(); return }
        if (!active) {
            if (tried) return
            tried = true
            if (!isHome(v)) { Log.i(TAG,"Skipped: foreground task is not One UI Home"); return }
            val root = generateSequence(v) { it.parent as? View }
                .firstOrNull { it.javaClass.name == ROOT } ?: return
            if (!root.isAttachedToWindow || root.display?.displayId != 0 ||
                root.width <= 0 || root.height <= 0) return
            active = true
            user = who
            controller = WeakReference(p)
            rootRef = WeakReference(root)
            edge = Edge(root).also { root.overlay.add(it) }
            loadStatic(root,epoch,who)
            Log.i(TAG,"Home shade transition started")
        }
        if (controller?.get() !== p || user != who) { reset(); return }
        val root = rootRef?.get() ?: run { reset(); return }
        if (!root.isAttachedToWindow) { reset(); return }
        // Retain the session when fully open, so the closing swipe uses
        // the same edge. Do not style the settled notification panel.
        edge?.move(f)
        if (f >= .999f) return
        val now = SystemClock.uptimeMillis()
        if (now-lastRequest >= 80L) {
            lastRequest = now
            val token = epoch
            WallpaperSurfaceSource.requestHome { bitmap ->
                if (token != epoch || !active || currentUser() != who ||
                    rootRef?.get() !== root || km.isKeyguardLocked) {
                    bitmap.recycle()
                    return@requestHome
                }
                live = true
                edge?.setTexture(bitmap,true)
            }
        }
    }

    private fun loadStatic(root: View, token: Int, who: Int) {
        val context = root.context
        worker.execute {
            val bitmap = runCatching {
                val wm = WallpaperManager.getInstance(context)
                if (wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) != null) return@runCatching null
                wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { fd ->
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) return@use null
                    opts.inSampleSize = 1
                    while (maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize > 1440)
                        opts.inSampleSize *= 2
                    opts.inJustDecodeBounds = false
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,opts)
                }
            }.getOrNull()
            main.post {
                if (bitmap == null) return@post
                if (token != epoch || !active || live || currentUser() != who ||
                    rootRef?.get() !== root ||
                    context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) {
                    bitmap.recycle()
                    return@post
                }
                edge?.setTexture(bitmap,false)
            }
        }
    }

    private fun reset() {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { reset() }; return }
        if (!active && !tried && edge == null) return
        epoch++
        edge?.let { old ->
            rootRef?.get()?.overlay?.remove(old)
            old.release()
        }
        edge = null
        rootRef = null
        controller = null
        active = false
        tried = false
        live = false
        lastRequest = -1000L
        user = -1
    }

    fun refresh() { main.post { if (!enabled()) reset() } }

    private class Edge(root: View): Drawable() {
        private val owner = WeakReference(root)
        private val path = Path()
        private val radii = FloatArray(4)
        private val xy = IntArray(2)
        private var lens: BackdropV2Lens? = null
        private var texture: BackdropFrame? = null
        private var fraction = 0f
        private var logged = false
        private var lastW = 0
        private var lastH = 0
        private var lastRadius = 0f
        init { setVisible(false,false) }

        fun setTexture(bitmap: Bitmap, surface: Boolean) {
            val v = owner.get() ?: return
            if (v.width <= 0 || v.height <= 0 || bitmap.isRecycled) return
            val w = v.width
            val h = v.height
            v.getLocationOnScreen(xy)
            val s = maxOf(w.toFloat()/bitmap.width,h.toFloat()/bitmap.height)
            val bw = if (surface) w else (bitmap.width*s).roundToInt()
            val bh = if (surface) h else (bitmap.height*s).roundToInt()
            val l = xy[0]+(w-bw)/2
            val t = xy[1]+(h-bh)/2
            texture = BackdropFrame(bitmap,Rect(l,t,l+bw,t+bh),bitmap.width.toFloat()/bw)
            if (!logged) { logged = true; Log.i(TAG,"Wallpaper texture ready; liveSurface=$surface") }
            invalidateSelf()
        }

        fun move(f: Float) {
            val v = owner.get() ?: return
            val next = f.coerceIn(0f,1f)
            if (bounds.width() != v.width || bounds.height() != v.height)
                setBounds(0,0,v.width,v.height)
            val visible = next > .001f && next < .999f
            if (isVisible != visible) setVisible(visible,false)
            if (fraction != next) { fraction = next; invalidateSelf() }
        }

        override fun draw(canvas: Canvas) {
            val v = owner.get() ?: return
            val frame = texture ?: return
            if (!isVisible || !canvas.isHardwareAccelerated || frame.bitmap.isRecycled ||
                v.width <= 0 || v.height <= 0) return
            val density = v.resources.displayMetrics.density
            val w = v.width
            val h = v.height
            val radius = minOf(54f*density,w*.5f,h*.5f)
            if (lastW != w || lastH != h || lastRadius != radius) {
                lastW = w; lastH = h; lastRadius = radius
                path.rewind()
                path.addRoundRect(0f,0f,w.toFloat(),h.toFloat(),radius,radius,Path.Direction.CW)
                radii.fill(radius)
            }
            // Native fraction defines a translating, fixed-size rounded sheet.
            val shift = (fraction-1f)*h
            val opacity = minOf(fraction/.10f,(1f-fraction)/.12f,1f).coerceIn(0f,1f)
            v.getLocationOnScreen(xy)
            val save = canvas.save()
            try {
                canvas.translate(0f,shift)
                Guard.run("$TAG.lens",Unit) {
                    val renderer = lens ?: BackdropV2Lens().also { lens = it }
                    renderer.draw(canvas,path,frame,xy[0].toFloat(),xy[1]+shift,
                        w.toFloat(),h.toFloat(),radii,28f*density,20f*density,
                        continuousEdge = true,fast = (v.display?.refreshRate ?: 60f)>90f,
                        opacity = opacity)
                }
            } finally { canvas.restoreToCount(save) }
        }

        fun release() {
            setVisible(false,false)
            texture = null
            Guard.run("$TAG.clear",Unit) { lens?.clearTexture() }
            lens = null
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
