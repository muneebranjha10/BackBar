package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.WallpaperManager
import com.backbar.crystal.xposed.hook.openHostWallpaper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
    private var lastAttempt = -1000L
    private var lastReason = ""
    private var scheduled = false
    private var candidate: WeakReference<Any>? = null
    private var routeLogged = false
    private var epoch = 0
    private var user = -1
    private var lastRequest = -1000L
    private var live = false
    private var staticBitmap: Bitmap? = null
    private var staticUser = -1
    private var staticAt = 0L
    private var staticLoading = false
    private var staticGeneration = 0
    private var lastWarm = -10000L

    private fun enabled() = GlassConfig.enabled &&
        ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)

    fun install(): Int {
        val type = HookEnv.findClass(PANEL)
        var hooks = 0
        // All three are declared on the supplied Samsung SystemUI DEX.
        // Some launcher external-touch paths update fraction directly.
        for (name in listOf("setExpandedHeightInternal","setExpandedFraction","updateExpandedHeight\$1","setExpandedHeight")) {
            hooks += type.hookAllAfter(name) { chain,_ ->
                val p = chain.thisObject ?: return@hookAllAfter
                enqueue(p,name)
            }
        }
        hooks += HookEnv.findClass("com.android.systemui.shade.NotificationPanelViewController\$TouchHandler")
            .hookAllAfter("handleTouch\$1") { chain,_ ->
                chain.thisObject.field("this\$0")?.let { enqueue(it,"external touch") }
            }
        hooks += HookEnv.findClass("com.android.systemui.shade.NotificationPanelView")
            .hookAllAfter("dispatchDraw") { chain,_ ->
                val view = chain.thisObject as? View ?: return@hookAllAfter
                val p = view.field("mTouchHandler").field("this\$0") ?: return@hookAllAfter
                // In fallback builds where native callbacks weren't invoked,
                // discover from the actual drawn panel, not a global view.
                if (enabled() && (p.field("mExpandedFraction") as? Float ?: 0f) > .001f)
                    enqueue(p,"panel draw")
            }
        hooks += type.hookAllAfter("onBarStateChanged") { chain,_ ->
            if (chain.args.firstOrNull() != 0) reset()
        }
        hooks += type.hookAllAfter("setBouncerShowing") { chain,_ ->
            if (chain.thisObject.field("mBouncerShowing") == true) reset()
        }
        DozeTracker.addListener { if (DozeTracker.isDozing) main.post { reset() } }
        Log.i(TAG,"Installed native expansion hooks=$hooks")
        return hooks
    }

    private fun report(reason: String) {
        if (reason == lastReason) return
        lastReason = reason
        Log.i(TAG,reason)
    }

    private fun enqueue(p: Any, route: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        if (!enabled()) { if (active) reset(); report("Native shade transition disabled"); return }
        candidate = WeakReference(p)
        if (!routeLogged) {
            routeLogged = true
            Log.i(TAG,"Expansion callback received: $route")
        }
        if (scheduled) return
        scheduled = true
        // Coalesce nested controller methods to one update per vsync.
        android.view.Choreographer.getInstance().postFrameCallback {
            scheduled = false
            candidate?.get()?.let { Guard.run(TAG,Unit) { update(it) } }
        }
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
        val fraction = (p.field("mExpandedFraction") as? Float)?.takeIf { it.isFinite() } ?: run { report("Missing native expansion fraction"); reset(); return }
        val f = fraction.coerceIn(0f,1f)
        val v = p.field("mView") as? View ?: run { reset(); return }
        val km = v.context.getSystemService(KeyguardManager::class.java) ?: run { reset(); return }
        val state = p.field("mKeyguardStateController")
        val unlocked = p.field("mBarState") == 0 && state.field("mShowing") == false &&
            p.field("mBouncerShowing") == false && p.field("mDozing") == false &&
            !DozeTracker.isDozing && !km.isKeyguardLocked
        val who = currentUser()
        // QS expansion is a normal part of Samsung's split shade gesture.
        // Do not tear down a Home-originated edge just because QS expands.
        // Keep all lock, user, doze and heads-up restrictions.
        val blocked = when {
            !enabled() -> "disabled"
            !unlocked -> "not unlocked"
            who == null || v.context.call("getUserId") != who -> "user mismatch"
            p.field("mExpandingFromHeadsUp") == true -> "heads-up"
            else -> null
        }
        if (blocked != null) {
            report("Skipped: $blocked")
            reset(); return
        }
        val current = who ?: return
        if (f <= .001f) {
            reset()
            val now = SystemClock.uptimeMillis()
            if (now-lastWarm >= 1500L && isHome(v)) {
                lastWarm = now
                warmStatic(v,current)
                WallpaperSurfaceSource.requestHome { _ -> }
            }
            return
        }
        if (!active) {
            val now = SystemClock.uptimeMillis()
            if (now-lastAttempt < 120L) return
            lastAttempt = now
            tried = true
            if (!isHome(v)) { report("Skipped: foreground task is not confirmed One UI Home"); return }
            val root = generateSequence(v) { it.parent as? View }
                .firstOrNull { it.javaClass.name == ROOT } ?: run { report("Shade root not found"); return }
            if (!root.isAttachedToWindow || root.display?.displayId != 0 ||
                root.width <= 0 || root.height <= 0) { report("Shade root not ready"); return }
            active = true
            user = current
            controller = WeakReference(p)
            rootRef = WeakReference(root)
            edge = Edge(root).also { root.overlay.add(it) }
            WallpaperSurfaceSource.recentHomeBitmap()?.let { bitmap ->
                live = true
                edge?.setTexture(bitmap,true)
            }
            if (!live && staticUser == current && SystemClock.uptimeMillis()-staticAt < 10000L)
                staticBitmap?.let { edge?.setTexture(it,false) }
            warmStatic(root,current)
            report("Home shade transition started")
        }
        if (controller?.get() !== p || user != current) { reset(); return }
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
                if (token != epoch || !active || currentUser() != current ||
                    rootRef?.get() !== root || km.isKeyguardLocked) {
                    // WallpaperSurfaceSource retains the borrowed frame.
                    return@requestHome
                }
                live = true
                edge?.setTexture(bitmap,true)
            }
        }
    }

    // Warm a bounded, same-user static wallpaper cache outside the swipe's
    // render path. Never substitute the lock wallpaper or capture the display.
    private fun warmStatic(root: View, who: Int) {
        val now = SystemClock.uptimeMillis()
        if (staticLoading || (staticUser == who && now-staticAt < 10000L)) return
        if (staticUser != who) { staticBitmap = null; staticUser = who }
        staticAt = now
        staticLoading = true
        val generation = ++staticGeneration
        val context = root.context
        worker.execute {
            val bitmap = runCatching {
                val wm = WallpaperManager.getInstance(context)
                if (wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) != null) return@runCatching null
                wm.openHostWallpaper(WallpaperManager.FLAG_SYSTEM)?.use { fd ->
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) return@use null
                    opts.inSampleSize = 1
                    while (maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize > 1080)
                        opts.inSampleSize *= 2
                    opts.inJustDecodeBounds = false
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,opts)
                }
            }.onFailure { Log.i(TAG,"Home wallpaper load unavailable: ${it.javaClass.simpleName}") }.getOrNull()
            main.post {
                if (generation != staticGeneration) { bitmap?.recycle(); return@post }
                staticLoading = false
                if (!enabled() || currentUser() != who ||
                    context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) {
                    bitmap?.recycle()
                    return@post
                }
                staticBitmap = bitmap
                staticAt = SystemClock.uptimeMillis()
                if (bitmap == null) {
                    Log.i(TAG,"Static home wallpaper unavailable; waiting for wallpaper surface")
                } else {
                    Log.i(TAG,"Static home wallpaper preloaded")
                    if (active && user == who && !live) edge?.setTexture(bitmap,false)
                }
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
        lastAttempt = -1000L
        user = -1
    }

    fun refresh() { main.post {
        if (!enabled()) {
            reset()
            staticGeneration++
            staticLoading = false
            staticBitmap = null
            staticUser = -1
            staticAt = 0L
        }
    } }

    private class Edge(root: View): Drawable() {
        private val owner = WeakReference(root)
        private val path = Path()
        private val radii = FloatArray(4)
        private val xy = IntArray(2)
        private val fallback = Paint(Paint.ANTI_ALIAS_FLAG)
        private var gradient: LinearGradient? = null
        private var lastRender = ""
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
            v.postInvalidateOnAnimation()
        }

        fun move(f: Float) {
            val v = owner.get() ?: return
            val next = f.coerceIn(0f,1f)
            if (bounds.width() != v.width || bounds.height() != v.height)
                setBounds(0,0,v.width,v.height)
            val visible = next > .001f && next < .999f
            if (isVisible != visible) setVisible(visible,false)
            if (fraction != next) { fraction = next; invalidateSelf(); v.postInvalidateOnAnimation() }
        }

        override fun draw(canvas: Canvas) {
            val v = owner.get() ?: return
            val frame = texture?.takeUnless { it.bitmap.isRecycled }
            if (!isVisible ||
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
                gradient = LinearGradient(0f,h-radius-32f*density,0f,h.toFloat(),
                    intArrayOf(Color.TRANSPARENT,0x24FFFFFF,0xB0FFFFFF.toInt()),
                    floatArrayOf(0f,.6f,1f),Shader.TileMode.CLAMP)
            }
            // Native fraction defines a translating, fixed-size rounded sheet.
            val shift = HomeCoverTransition.shift(fraction,h.toFloat())
            val opacity = HomeCoverTransition.opacity(fraction)
            v.getLocationOnScreen(xy)
            val save = canvas.save()
            try {
                canvas.translate(0f,shift)
                val glass = frame != null && canvas.isHardwareAccelerated && Guard.run("$TAG.lens",false) {
                    val renderer = lens ?: BackdropV2Lens().also { lens = it }
                    renderer.draw(canvas,path,frame,xy[0].toFloat(),xy[1]+shift,
                        w.toFloat(),h.toFloat(),radii,32f*density,23f*density,
                        continuousEdge = true,fast = (v.display?.refreshRate ?: 60f)>90f,
                        opacity = opacity)
                }
                if (!glass) {
                    // Visible, lightweight rounded transition even when no
                    // texture exists. It is NOT optical refraction.
                    canvas.clipRect(0f,maxOf(0f,h-radius-32f*density),w.toFloat(),h.toFloat())
                    fallback.style = Paint.Style.STROKE
                    fallback.strokeWidth = 1.5f*density
                    fallback.shader = gradient
                    fallback.alpha = (255f*opacity).toInt()
                    canvas.drawPath(path,fallback)
                }
                val status = if (glass) "REFRACTION_DRAWN" else "FALLBACK_DRAWN (no optical texture)"
                if (status != lastRender) { lastRender = status; Log.i(TAG,status) }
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
