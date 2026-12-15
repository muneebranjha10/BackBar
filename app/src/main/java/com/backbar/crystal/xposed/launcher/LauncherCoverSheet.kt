package com.backbar.crystal.xposed.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.navbar.PillGeometry
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.hookAllBefore
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * An unlocked, launcher-owned clock cover. It is not a keyguard and does
 * not replace the native notification shade, credentials, or system gestures.
 * The launcher APK declares both touch routes and WorkspaceViewModel.getCurrentState.
 */
internal object LauncherCoverSheet {
    private const val TAG = "LiquidBarHomeSheet"
    private const val ACTIVITY = "com.sec.android.app.launcher.Launcher"
    private const val WORKSPACE = "com.honeyspace.ui.honeypots.workspace.presentation.WorkspaceContainer"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var host: WeakReference<Activity>? = null
    private var workspace: WeakReference<View>? = null
    private var cover: Cover? = null
    private var animator: ValueAnimator? = null
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var initial = 0f
    private var initialWallpaperAlpha = 0f
    private var pointer = -1
    private var candidate = false
    private var dragging = false
    private var ownedStream = false
    private var receivingDown = false
    private var workspaceClass: Class<*>? = null
    private var remoteGesture = -1L
    private var remoteStartFraction = 0f
    private var remoteStartWallpaperAlpha = 0f
    private var remoteLast = 0L
    private val remoteTimeout = Runnable {
        if(remoteGesture>=0L) { remoteGesture=-1L; settle(0f); updateRemoteReady() }
    }
    private var revealPrepared = false
    private var hidePrepared = false
    private var capturingBackdrop = false
    private var lastBackdropAt = -10000L
    private var fullyOpened = false
    private var lastDecision = ""
    private val hitRect = Rect()
    private val rootXY = IntArray(2)
    private fun report(reason: String) {
        if (reason != lastDecision) { lastDecision = reason; Log.i(TAG,reason) }
    }
    private var wallpaper: Bitmap? = null
    private var wallpaperEpoch = 0
    private var lockWallpaper: Bitmap? = null
    private var lockWallpaperStamp = -1L
    private var lockWallpaperBusy = false
    private var lockWallpaperAttempt = -10000L
    private data class NativeClock(val image: Bitmap,val rect: FloatArray,val minute: Long)
    private var nativeClock: NativeClock? = null
    private var clockBusy = false
    private var clockGeneration = 0
    private var clockAttempt = -10000L
    private val clockWorker = Executors.newSingleThreadExecutor()
    private val refreshClock = object : Runnable {
        override fun run() {
            val a = host?.get() ?: return
            if (!enabled()) return
            requestClock(a)
            requestLockWallpaper(a)
            updateRemoteReady()
            HomeCoverReceiver.register(a)
            main.postDelayed(this,1000L)
        }
    }
    private fun requestClock(a: Activity) {
        val minute=System.currentTimeMillis()/60000L
        if (clockBusy || nativeClock?.minute==minute || android.os.SystemClock.uptimeMillis()-clockAttempt<1000L) return
        clockAttempt=android.os.SystemClock.uptimeMillis()
        clockBusy=true
        val token=clockGeneration
        clockWorker.execute {
            val result=runCatching {
                val bundle=a.contentResolver.call(PrefsContract.BASE_URI,"read_native_clock",null,null) ?: return@runCatching null
                val png=bundle.getByteArray("png") ?: return@runCatching null
                val rect=bundle.getFloatArray("rect") ?: return@runCatching null
                val stamp=bundle.getLong("minute",-1L)
                if (png.size>450000 || rect.size!=4 || stamp!=System.currentTimeMillis()/60000L) return@runCatching null
                BitmapFactory.decodeByteArray(png,0,png.size)?.let { NativeClock(it,rect,stamp) }
            }.getOrNull()
            main.post {
                clockBusy=false
                if (token!=clockGeneration || host?.get()!==a || !enabled()) { result?.image?.recycle();return@post }
                if(result!=null) { nativeClock=result; Log.i(TAG,"Native lockscreen clock ready");cover?.invalidateSelf();a.window.decorView.postInvalidateOnAnimation() }
            }
        }
    }
    private fun requestLockWallpaper(a: Activity) {
        val now=android.os.SystemClock.uptimeMillis()
        if(lockWallpaperBusy || now-lockWallpaperAttempt<2000L) return
        lockWallpaperAttempt=now
        lockWallpaperBusy=true
        val token=clockGeneration
        val previous=lockWallpaperStamp
        clockWorker.execute {
            val result=runCatching {
                val frame=a.contentResolver.call(PrefsContract.BASE_URI,"read_cover_wallpaper",null,null) ?: return@runCatching null
                val stamp=frame.getLong("stamp",-1L)
                if(stamp==previous || stamp<0L) return@runCatching null
                val jpeg=frame.getByteArray("jpeg") ?: return@runCatching null
                if(jpeg.size !in 1..320000) return@runCatching null
                BitmapFactory.decodeByteArray(jpeg,0,jpeg.size)?.let { it to stamp }
            }.getOrNull()
            main.post {
                lockWallpaperBusy=false
                if(token!=clockGeneration || host?.get()!==a || !enabled()) {
                    result?.first?.recycle();return@post
                }
                if(result!=null) {
                    lockWallpaper=result.first
                    lockWallpaperStamp=result.second
                    cover?.setLockWallpaper(result.first)
                    Log.i(TAG,"Native lock wallpaper received")
                }
            }
        }
    }
    private fun startClock(a: Activity) {
        main.removeCallbacks(refreshClock)
        requestClock(a)
        requestLockWallpaper(a)
        updateRemoteReady()
        HomeCoverReceiver.register(a)
        main.postDelayed(refreshClock,1000L)
    }
    private val back = OnBackInvokedCallback { closeAnimated() }
    private var backRegistered = false

    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)

    fun install() {
        val type = HookEnv.findClass(ACTIVITY) ?: run {
            Log.i(TAG,"Launcher activity class unavailable"); return
        }
        val workspaceType = HookEnv.findClass(WORKSPACE) ?: run {
            Log.i(TAG,"Workspace class unavailable"); return
        }
        workspaceClass = workspaceType
        HomeCoverReceiver.install()
        val dispatch = type.findMethod("dispatchTouchEvent") {
            it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java))
        } ?: run { Log.i(TAG,"Launcher touch dispatch unavailable"); return }
        val workspaceHooks = workspaceType.hookAllBefore("dispatchTouchEvent") { chain ->
            val v = chain.thisObject as? View ?: return@hookAllBefore
            val e = chain.args.firstOrNull() as? MotionEvent ?: return@hookAllBefore
            if (receivingDown && e.actionMasked == MotionEvent.ACTION_DOWN && normalHome(v))
                workspace = WeakReference(v)
        }
        val handle = dispatch.intercept { chain ->
            val a = chain.thisObject as? Activity ?: return@intercept chain.proceed()
            if (!type.isInstance(a) || a.packageName != "com.sec.android.app.launcher")
                return@intercept chain.proceed()
            val e = chain.args.firstOrNull() as? MotionEvent ?: return@intercept chain.proceed()
            if (Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
            if (!enabled() || !eligible(a)) {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) report(
                    "Swipe ignored: master=" + ModulePrefs.boolean(PrefKeys.ENABLED,false) +
                    " homeCover=" + ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false) +
                    " eligible=" + eligible(a))
                val wasOwned = ownedStream
                if (host?.get() === a) clear()
                if (wasOwned && e.actionMasked != MotionEvent.ACTION_DOWN) return@intercept true
                return@intercept chain.proceed()
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (host?.get() !== a) { clear(); host = WeakReference(a); startClock(a) }
                    if(remoteGesture>=0L) return@intercept true
                    ownedStream = cover != null
                    cancelAnimator()
                    recycleTracker()
                    tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                    downX = e.rawX
                    downY = e.rawY
                    initial = cover?.fraction ?: 0f
                    initialWallpaperAlpha = cover?.wallpaperAlpha ?: 0f
                    pointer = e.getPointerId(0)
                    dragging = ownedStream
                    candidate = ownedStream
                    if (ownedStream) return@intercept true
                    workspace = null
                    receivingDown = true
                    val result = try { chain.proceed() } finally { receivingDown = false }
                    val root = a.window.decorView
                    val direct = workspace?.get()?.takeIf { normalHome(it) }
                    // Samsung can deliver DOWN to its DragLayer rather than
                    // WorkspaceContainer. Resolve only a real visible HOME
                    // workspace whose on-screen bounds contain the gesture.
                    val resolved = direct ?: findHomeAt(root, workspaceType,e.rawX,e.rawY)
                    workspace = resolved?.let { WeakReference(it) }
                    candidate = resolved != null
                    root.getLocationOnScreen(rootXY)
                    val localY = e.rawY-rootXY[1]
                    val insets = root.rootWindowInsets
                    val top = maxOf(insets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0,
                        insets?.displayCutout?.safeInsetTop ?: 0)
                    val bottom = insets?.getInsets(WindowInsets.Type.systemGestures())?.bottom ?: 0
                    // Preserve real status-bar and system gesture regions.
                    if (localY < top || localY >= root.height-bottom) candidate = false
                    report("DOWN candidate=$candidate route=" +
                        (if (direct != null) "workspace-dispatch" else if (resolved != null) "visible-workspace" else "none") +
                        " outsideSystemBars=" + (localY >= top && localY < root.height-bottom))
                    result
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.pointerCount != 1 || e.getPointerId(0) != pointer) {
                        if (ownedStream) { closeAnimated(); return@intercept true }
                        candidate = false
                        return@intercept chain.proceed()
                    }
                    if (!candidate && !ownedStream) return@intercept chain.proceed()
                    tracker?.addMovement(e)
                    val dx = e.rawX-downX
                    val dy = e.rawY-downY
                    val slop = ViewConfiguration.get(a).scaledTouchSlop.toFloat()
                    if (!ownedStream && !dragging) {
                        if ((abs(dx)>slop*2f && abs(dx)>abs(dy)*1.5f) || dy < -slop*1.5f) {
                            candidate = false
                            report("Swipe ignored: horizontal or upward direction")
                            return@intercept chain.proceed()
                        }
                        if (dy <= slop || dy <= abs(dx)*1.08f)
                            return@intercept chain.proceed()
                        if (workspace?.get()?.let { normalHome(it) } != true) {
                            candidate = false
                            report("Swipe ignored: HOME workspace no longer active")
                            return@intercept chain.proceed()
                        }
                        // Create the local visual first; do not steal the gesture if it fails.
                        if (!Guard.run("$TAG.create",false) { attach(a) }) {
                            report("Swipe ignored: cover attach failed")
                            candidate = false
                            return@intercept chain.proceed()
                        }
                        val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                        try { chain.proceedWithArgs { it[0] = cancel } } finally { cancel.recycle() }
                        ownedStream = true
                        dragging = true
                        Log.i(TAG,"Launcher workspace downward swipe accepted")
                    }
                    val f=CoverSheetMotion.progress(initial,dy,a.window.decorView.height.toFloat())
                    moveCover(f,CoverSheetMotion.dragWallpaperAlpha(initial,initialWallpaperAlpha,f))
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (ownedStream) { closeAnimated(); true }
                    else { candidate = false; chain.proceed() }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!ownedStream) {
                        if (candidate) report("Gesture ended before downward cover activation: dx=${(e.rawX-downX).toInt()} dy=${(e.rawY-downY).toInt()}")
                        candidate = false
                        recycleTracker()
                        return@intercept chain.proceed()
                    }
                    tracker?.addMovement(e)
                    tracker?.computeCurrentVelocity(1000)
                    val velocity = tracker?.yVelocity ?: 0f
                    val f = cover?.fraction ?: 0f
                    val target = if (e.actionMasked == MotionEvent.ACTION_CANCEL) 0f
                        else CoverSheetMotion.target(f,velocity,a.resources.displayMetrics.density)
                    dragging = false
                    candidate = false
                    ownedStream = false
                    recycleTracker()
                    settle(target)
                    true
                }
                else -> if (ownedStream) true else chain.proceed()
            }
        }
        for (name in listOf("onPause","onDestroy","onConfigurationChanged"))
            type.hookAllAfter(name) { chain,_ -> if (host?.get() === chain.thisObject) clear() }
        type.hookAllAfter("onWindowFocusChanged") { chain,_ ->
            val a=chain.thisObject as? Activity ?: return@hookAllAfter
            if(chain.args.firstOrNull()==false) {
                if(host?.get()===a) clear()
            } else if(enabled()) {
                if(host?.get()!==a) { clear();host=WeakReference(a);loadWallpaper(a) }
                startClock(a)
                updateRemoteReady()
            }
        }
        type.hookAllAfter("onResume") { chain,_ ->
            val a = chain.thisObject as? Activity ?: return@hookAllAfter
            if (enabled()) {
                if (host?.get() !== a) { clear(); host = WeakReference(a) }
                loadWallpaper(a)
                startClock(a)
            }
        }
        ModulePrefs.addListener {
            main.post {
                if (!enabled()) clear()
                else host?.get()?.let { loadWallpaper(it) }
            }
        }
        Log.i(TAG,"Installed launcher dispatch=${handle != null}, workspace hooks=$workspaceHooks")
    }

    private fun updateRemoteReady() {
        val a=host?.get()
        val type=workspaceClass
        val ready=enabled() && a!=null && type!=null && eligible(a) && runCatching {
            val root=a.window.decorView
            fun hasHome(v:View):Boolean {
                if(!v.isShown || v.width<=0 || v.height<=0) return false
                if(type.isInstance(v) && normalHome(v)) return true
                if(v is ViewGroup) for(i in 0 until v.childCount) if(hasHome(v.getChildAt(i))) return true
                return false
            }
            hasHome(root)
        }.getOrDefault(false)
        HomeCoverReceiver.ready=ready && remoteGesture<0L
    }

    // Receive only visual gesture progress from the verified SystemUI status
    // bar. No MotionEvent injection, keyguard state changes or unlock calls.
    fun remoteStart(id:Long,delta:Float) {
        val a=host?.get() ?: return
        if(!enabled() || !eligible(a) || remoteGesture>=0L) return
        if(!Guard.run("$TAG.remoteAttach",false) { attach(a) }) {
            report("Status-bar cover attach failed")
            return
        }
        cancelAnimator()
        remoteGesture=id
        remoteStartFraction=cover?.fraction ?: 0f
        remoteStartWallpaperAlpha=cover?.wallpaperAlpha ?: 0f
        HomeCoverReceiver.ready=false
        remoteMove(id,delta)
        Log.i(TAG,"Status-bar gesture opened launcher cover")
    }
    fun remoteMove(id:Long,delta:Float) {
        if(remoteGesture!=id || !delta.isFinite()) return
        val a=host?.get() ?: return
        if(!enabled() || !eligible(a)) { clear();return }
        remoteLast=android.os.SystemClock.uptimeMillis()
        main.removeCallbacks(remoteTimeout)
        main.postDelayed(remoteTimeout,5000L)
        val f=CoverSheetMotion.progress(remoteStartFraction,delta,a.window.decorView.height.toFloat())
        moveCover(f,CoverSheetMotion.dragWallpaperAlpha(remoteStartFraction,remoteStartWallpaperAlpha,f))
    }
    fun remoteEnd(id:Long,delta:Float,velocity:Float,cancel:Boolean) {
        if(remoteGesture!=id) return
        remoteMove(id,delta)
        if(remoteGesture!=id) return
        remoteGesture=-1L
        main.removeCallbacks(remoteTimeout)
        val a=host?.get() ?: return
        val target=if(cancel) 0f else CoverSheetMotion.target(cover?.fraction ?: 0f,velocity,a.resources.displayMetrics.density)
        settle(target)
        updateRemoteReady()
        Log.i(TAG,"Status-bar cover settled target=$target")
    }

    /** Accept only an explicit HOME screen state, never guess from package alone. */
    private fun normalHome(v: View): Boolean {
        if (!v.isShown || !v.isAttachedToWindow || v.display?.displayId != 0) return false
        // b is the field identified in the supplied launcher version.
        // If the obfuscated name differs, discover the typed view-model
        // field instead; no broad invocation on unrelated objects.
        val model = v.field("b")?.takeIf { it.javaClass.simpleName.contains("WorkspaceViewModel") }
            ?: generateSequence(v.javaClass as Class<*>?) { it.superclass }
                .flatMap { it.declaredFields.asSequence() }
                .firstOrNull { it.type.simpleName.contains("WorkspaceViewModel") }
                ?.let { f -> runCatching { f.isAccessible = true; f.get(v) }.getOrNull() }
            ?: v.field("b") ?: return false
        val raw = model.call("getCurrentState") ?: return false
        val state = if (raw.call("getScreenName") != null) raw else raw.call("getValue") ?: raw
        val screen = state.call("getScreenName")
        val name = when (screen) {
            is Enum<*> -> screen.name
            is String -> screen
            else -> null
        }
        return name.equals("HOME", ignoreCase = true)
    }

    private fun findHomeAt(v: View, workspaceType: Class<*>, x: Float, y: Float): View? {
        if (!v.isShown || v.width <= 0 || v.height <= 0) return null
        if (workspaceType.isInstance(v) && normalHome(v)) {
            v.getLocationOnScreen(rootXY)
            if (x >= rootXY[0] && x < rootXY[0]+v.width &&
                y >= rootXY[1] && y < rootXY[1]+v.height &&
                v.getGlobalVisibleRect(hitRect) && !hitRect.isEmpty) return v
        }
        if (v is ViewGroup) for (i in v.childCount-1 downTo 0) {
            findHomeAt(v.getChildAt(i),workspaceType,x,y)?.let { return it }
        }
        return null
    }

    private fun eligible(a: Activity): Boolean {
        val root = a.window.decorView
        val km = a.getSystemService(KeyguardManager::class.java) ?: return false
        return !a.isFinishing && !a.isDestroyed && root.isAttachedToWindow && root.hasWindowFocus() &&
            root.display?.displayId == 0 && root.width > 0 && root.height > root.width &&
            !km.isKeyguardLocked && !km.isDeviceLocked &&
            a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0
    }

    private fun loadWallpaper(a: Activity) {
        val token = ++wallpaperEpoch
        worker.execute {
            val result = runCatching {
                val wm = WallpaperManager.getInstance(a)
                if (wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) != null) return@runCatching null
                wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { fd ->
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,options)
                    if (options.outWidth <= 0 || options.outHeight <= 0) return@use null
                    options.inSampleSize = 1
                    while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize > 1440)
                        options.inSampleSize *= 2
                    options.inJustDecodeBounds = false
                    options.inPreferredConfig = Bitmap.Config.ARGB_8888
                    BitmapFactory.decodeFileDescriptor(fd.fileDescriptor,null,options)
                }
            }.getOrNull()
            main.post {
                if (wallpaperEpoch != token || host?.get() !== a || !enabled()) {
                    result?.recycle(); return@post
                }
                if(result!=null) wallpaper = result
            }
        }
    }

    private fun attach(a: Activity): Boolean {
        if (cover != null) return true
        if (!eligible(a)) return false
        val root = a.window.decorView
        startClock(a)
        val image = captureOwnWindow(root,wallpaper)
        lastBackdropAt = android.os.SystemClock.uptimeMillis()
        val drawable = Cover(root,image,lockWallpaper)
        drawable.setBounds(0,0,root.width,root.height)
        root.overlay.add(drawable)
        cover = drawable
        fullyOpened = false
        revealPrepared = false
        hidePrepared = false
        if (!backRegistered) {
            runCatching { a.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY,back) }.onSuccess { backRegistered = true }
        }
        return true
    }

    // One ephemeral copy of the launcher's OWN view tree, never the display,
    // another app, notification UI, or a secure window. No file or network I/O.
    private fun captureOwnWindow(root: View,wallpaper: Bitmap?,maxEdge: Float = 720f): Bitmap? = runCatching {
        // Only the active unlocked launcher; never record a secure window,
        // another app, or the system shade. Suppress our own overlay during
        // recording to prevent recursive ghost images.
        val a=host?.get() ?: return@runCatching null
        if(capturingBackdrop || a.window.decorView!==root || !eligible(a) ||
            root.width<=0 || root.height<=0) return@runCatching null
        val scale = minOf(1f,maxEdge/maxOf(root.width,root.height))
        val bitmap = Bitmap.createBitmap((root.width*scale).roundToInt().coerceAtLeast(1),
            (root.height*scale).roundToInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.drawColor(Color.TRANSPARENT)
        c.scale(bitmap.width.toFloat()/root.width,bitmap.height.toFloat()/root.height)
        if (wallpaper != null && !wallpaper.isRecycled) drawCrop(c,wallpaper,root.width,root.height)
        capturingBackdrop=true
        try { root.draw(c) } catch(t:Throwable) { bitmap.recycle();throw t }
        finally { capturingBackdrop=false }
        bitmap
    }.onFailure { HookEnv.log("$TAG: own-window snapshot unavailable",it) }.getOrNull()

    private fun drawCrop(c: Canvas,b: Bitmap,w: Int,h: Int) {
        val s = maxOf(w.toFloat()/b.width,h.toFloat()/b.height)
        val l = (w-b.width*s)/2f; val t = (h-b.height*s)/2f
        c.drawBitmap(b,null,RectF(l,t,l+b.width*s,t+b.height*s),Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun refreshMovingBackdrop(c:Cover, alpha:Float) {
        if(alpha>=.92f || (!hidePrepared && !revealPrepared)) return
        val now=android.os.SystemClock.uptimeMillis()
        // Keep captures off the 120Hz geometry path. New immutable-in-use
        // bitmap each time; do not recycle a frame still held by RenderThread.
        if(now-lastBackdropAt<96L) return
        lastBackdropAt=now
        val a=host?.get() ?: return
        if(!eligible(a)) return
        captureOwnWindow(a.window.decorView,wallpaper,640f)?.let(c::updateBackdrop)
    }

    private fun moveCover(f: Float, wallpaperAlpha: Float) {
        val c = cover ?: return
        // Animate the actual launcher views as the fully opened clock
        // cover rises. A partial opening that is cancelled is not an unlock.
        if (fullyOpened && f < .999f && !revealPrepared) {
            val root = host?.get()?.window?.decorView
            if (root != null) revealPrepared = Guard.run("$TAG.reveal",false) {
                FluidUnlock.beginCoverReveal(root)
            }
        }
        if (revealPrepared) Guard.run("$TAG.revealFrame",Unit) {
            FluidUnlock.updateCoverReveal(f)
        } else if (hidePrepared) Guard.run("$TAG.hideFrame",Unit) {
            FluidUnlock.updateCoverHide(wallpaperAlpha)
        }
        refreshMovingBackdrop(c,wallpaperAlpha)
        c.move(f,wallpaperAlpha)
    }

    private fun closeAnimated() { settle(0f) }
    private fun settle(target: Float) {
        val c = cover ?: return
        cancelAnimator()
        val startFraction=c.fraction
        val startAlpha=c.wallpaperAlpha
        // Only a committed open reverses the icon fly-in. A short drag
        // leaves the visible Home icons unchanged behind clear glass.
        if(target==1f && !fullyOpened && !hidePrepared && c.hasLockWallpaper()) {
            host?.get()?.window?.decorView?.let { root ->
                hidePrepared=Guard.run("$TAG.hide",false) { FluidUnlock.beginCoverHide(root) }
            }
        }
        val anim = ValueAnimator.ofFloat(0f,1f).apply {
            duration = (180L+(180f*abs(target-startFraction)).toLong())
            interpolator = DecelerateInterpolator(1.7f)
        }
        animator = anim
        Log.i(TAG,"Cover release target=$target wallpaperStart=$startAlpha")
        anim.addUpdateListener {
            if (animator === anim) {
                val p=it.animatedValue as Float
                moveCover(startFraction+(target-startFraction)*p,
                    CoverSheetMotion.settleWallpaperAlpha(startAlpha,target,p))
            }
        }
        anim.addListener(object: AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (animator !== anim) return
                animator = null
                if (target == 0f) {
                    val reveal = revealPrepared
                    removeCover(keepReveal = reveal)
                    if (reveal) FluidUnlock.completeCoverReveal()
                } else {
                    c.move(1f,1f)
                    fullyOpened = true
                    if (revealPrepared || hidePrepared) FluidUnlock.cancelCoverReveal()
                    revealPrepared = false
                    hidePrepared = false
                }
            }
        })
        anim.start()
    }
    private fun cancelAnimator() {
        val old = animator; animator = null
        old?.removeAllUpdateListeners(); old?.removeAllListeners(); old?.cancel()
    }
    private fun recycleTracker() { tracker?.recycle(); tracker = null }
    private fun removeCover(keepReveal: Boolean = false) {
        val a = host?.get()
        cover?.let { a?.window?.decorView?.overlay?.remove(it); it.release() }
        cover = null
        fullyOpened = false
        revealPrepared = false
        hidePrepared = false
        if (!keepReveal) FluidUnlock.cancelCoverReveal()
        if (backRegistered) runCatching { a?.onBackInvokedDispatcher?.unregisterOnBackInvokedCallback(back) }
        backRegistered = false
    }
    private fun clear() {
        HomeCoverReceiver.ready=false
        remoteGesture=-1L
        main.removeCallbacks(remoteTimeout)
        cancelAnimator()
        removeCover()
        recycleTracker()
        workspace = null
        candidate = false; dragging = false; ownedStream = false; receivingDown = false
        wallpaperEpoch++
        // Launcher lifecycle/focus changes are not wallpaper changes.
        // Keep same-user in-memory assets across focus loss, but discard
        // them if the user switches the feature off.
        main.removeCallbacks(refreshClock)
        clockGeneration++
        if (!enabled()) {
            wallpaper=null
            nativeClock=null
            lockWallpaper=null
            lockWallpaperStamp=-1L
        }
        lockWallpaperAttempt = -10000L
        clockAttempt = -10000L
        host = null
    }

    private class Cover(root: View,image: Bitmap?,wallpaper: Bitmap?) : Drawable() {
        private val owner = WeakReference(root)
        private val w = root.width
        private val h = root.height
        private val d = root.resources.displayMetrics.density
        private val radius = minOf(42f*d,w*.5f,h*.5f)
        private val shape = Path().apply { addRoundRect(RectF(0f,0f,w.toFloat(),h.toFloat()),floatArrayOf(0f,0f,0f,0f,radius,radius,radius,radius),Path.Direction.CW) }
        private val radii = floatArrayOf(0f,0f,radius,radius)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val xy = IntArray(2)
        private var frame = image?.let { BackdropFrame(it,Rect(0,0,w,h),it.width.toFloat()/w) }
        private var lens: BackdropV2Lens? = null
        private var body: RenderNode? = null
        private var lockFrame: BackdropFrame? = null
        private var pillLens: BackdropV2Lens? = null
        private val pillPath = Path()
        private val pillRadii = FloatArray(4)
        private val pillRect = RectF()
        private val nativeClockRect = RectF()
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pillBox = PillGeometry.calculateKeyguard(w,w,h)
        private val showPill = ModulePrefs.boolean(PrefKeys.IOS_NAV_BAR,false) && runCatching {
            android.provider.Settings.Secure.getInt(root.context.contentResolver,"navigation_mode",-1)!=0
        }.getOrDefault(true)
        private val wallpaperColors = runCatching { WallpaperManager.getInstance(root.context)
            .getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        private val fallbackBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f,0f,w*.8f,h.toFloat(),
                wallpaperColors?.primaryColor?.toArgb() ?: 0xFF30384E.toInt(),
                wallpaperColors?.secondaryColor?.toArgb() ?: 0xFF141926.toInt(),Shader.TileMode.CLAMP)
        }
        private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xDFFFFFFF.toInt()
            typeface = Typeface.create("sans-serif-condensed",Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 52f*d
        }
        private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 17f*d
            typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
        }
        private var lastMinute = -1L
        private var clock = ""
        private var date = ""
        private var glassStatus = false
        private var reported = false
        var fraction = 0f
            private set
        var wallpaperAlpha = 0f
            private set
        init {
            if(wallpaper!=null) setLockWallpaper(wallpaper)
            updateClock(root)
        }
        fun setLockWallpaper(bitmap: Bitmap) {
            if(bitmap.isRecycled) return
            Guard.run("$TAG.lockWallpaper",Unit) {
                val scale=maxOf(w.toFloat()/bitmap.width,h.toFloat()/bitmap.height)
                val bw=(bitmap.width*scale).roundToInt()
                val bh=(bitmap.height*scale).roundToInt()
                val left=(w-bw)/2
                val top=(h-bh)/2
                val node=RenderNode("LiquidBarLockCoverWallpaper")
                node.setPosition(0,0,w,h)
                val c=node.beginRecording()
                try { drawCrop(c,bitmap,w,h) } finally { node.endRecording() }
                body?.discardDisplayList()
                body=node
                lockFrame=BackdropFrame(bitmap,Rect(left,top,left+bw,top+bh),bitmap.width.toFloat()/bw)
                invalidateSelf()
                owner.get()?.postInvalidateOnAnimation()
            }
        }
        fun hasLockWallpaper(): Boolean = body!=null
        fun updateBackdrop(bitmap:Bitmap) {
            if(bitmap.isRecycled) return
            frame=BackdropFrame(bitmap,Rect(0,0,w,h),bitmap.width.toFloat()/w)
        }
        private fun drawMovingPill(canvas:Canvas,shift:Float) {
            if(!showPill) return
            val box=pillBox ?: return
            pillRect.set(box.left,box.top,box.right,box.bottom)
            val pw=pillRect.width();val ph=pillRect.height();val pr=ph*.5f
            val useLock=wallpaperAlpha>=.98f && lockFrame!=null
            val texture=if(useLock) lockFrame else frame
            val textureY=if(useLock) pillRect.top else pillRect.top+shift
            val save=canvas.save()
            try {
                canvas.translate(pillRect.left,pillRect.top)
                pillPath.rewind();pillPath.addRoundRect(0f,0f,pw,ph,pr,pr,Path.Direction.CW)
                pillRadii.fill(pr)
                val glass=texture!=null && Guard.run("$TAG.pill",false) {
                    val shader=pillLens ?: BackdropV2Lens().also { pillLens=it }
                    shader.draw(canvas,pillPath,texture,pillRect.left,textureY,pw,ph,
                        pillRadii,pr,ph*.22f,fast=true,credentialCapsule=true,dispersionOverride=.035f)
                }
                pillPaint.style=Paint.Style.FILL
                pillPaint.color=if(glass) 0x38FFFFFF else Color.WHITE
                canvas.drawPath(pillPath,pillPaint)
                if(glass) {
                    pillPaint.style=Paint.Style.STROKE; pillPaint.strokeWidth=maxOf(1f,ph*.08f)
                    pillPaint.color=0xA0FFFFFF.toInt(); canvas.drawPath(pillPath,pillPaint)
                }
            } finally { canvas.restoreToCount(save) }
        }
        private fun updateClock(v: View) {
            val now = System.currentTimeMillis()
            if (now/60000L == lastMinute) return
            lastMinute = now/60000L
            val instant = Date(now)
            clock = DateFormat.getTimeFormat(v.context).format(instant)
            date = DateFormat.format("EEEE, MMMM d",instant).toString()
            // Large condensed clock fits the actual screen width.
            clockPaint.textScaleX = 1f
            clockPaint.textScaleX = minOf(1f,w*.87f/maxOf(1f,clockPaint.measureText(clock)))
        }
        fun move(f: Float, alpha: Float) {
            fraction = f.coerceIn(0f,1f)
            wallpaperAlpha = alpha.coerceIn(0f,1f)
            invalidateSelf()
            owner.get()?.postInvalidateOnAnimation()
        }
        override fun draw(canvas: Canvas) {
            val v = owner.get() ?: return
            if (capturingBackdrop || fraction <= 0f) return
            updateClock(v)
            val shift = (fraction-1f)*h
            val save = canvas.save()
            try {
                canvas.translate(0f,shift)
                val inside = canvas.save()
                try {
                    canvas.clipPath(shape)
                    // During the finger-follow opening, no wallpaper or
                    // opaque panel is drawn. The actual Home stays visible
                    // through the glass. Only a committed release reveals it.
                    // Never replace an unavailable lock wallpaper with a fake dark gradient.
                    val alpha=if(body!=null) wallpaperAlpha else 0f
                    if(alpha<1f) {
                        paint.shader=null
                        paint.style=Paint.Style.FILL
                        paint.color=Color.argb((2f*(1f-alpha)).toInt(),255,255,255)
                        canvas.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint)
                    }
                    if(alpha>0f) {
                        val node=body
                        if(node!=null && canvas.isHardwareAccelerated) {
                            node.alpha=alpha
                            canvas.drawRenderNode(node)
                        }
                    }
                    // Clock is attached to the moving sheet from the start,
                    // even when wallpaper opacity is exactly zero.
                    val clockAlpha=CoverSheetMotion.clockOpacity(fraction)
                    val native=nativeClock?.takeIf { it.minute==System.currentTimeMillis()/60000L && !it.image.isRecycled }
                    if(native!=null) {
                        val r=native.rect
                        nativeClockRect.set(r[0]*w,r[1]*h,r[2]*w,r[3]*h)
                        paint.color=Color.WHITE;paint.style=Paint.Style.FILL;paint.isFilterBitmap=true
                        paint.alpha=(255f*clockAlpha).toInt()
                        canvas.drawBitmap(native.image,null,nativeClockRect,paint)
                        paint.alpha=255
                    } else {
                        datePaint.alpha=(255f*clockAlpha).toInt()
                        clockPaint.alpha=(223f*clockAlpha).toInt()
                        canvas.drawText(date,w*.5f,84f*d,datePaint)
                        canvas.drawText(clock,w*.5f,96f*d-clockPaint.ascent(),clockPaint)
                    }
                    // This is an unlocked home cover, not a credential UI.
                    // The original pill is drawn after the edge shader so it
                    // remains legible and moves with the same canvas translation.
                } finally { canvas.restoreToCount(inside) }
                val f = frame
                val opacity = CoverSheetMotion.edgeOpacity(fraction,if(body!=null)wallpaperAlpha else 0f)
                val drawn = f != null && opacity > 0f && canvas.isHardwareAccelerated &&
                    Guard.run("$TAG.lens",false) {
                        val l = lens ?: BackdropV2Lens().also { lens = it }
                        // Texture uses launcher-local coordinates. Translate
                        // only the glass geometry, not the underlying icons.
                        l.draw(canvas,shape,f,0f,shift,w.toFloat(),h.toFloat(),radii,
                            32f*d,7f*d,continuousEdge=true,
                            fast=(v.display?.refreshRate ?: 60f)>90f,opacity=opacity,
                            dispersionOverride=.012f,clearCover=true)
                    }
                // No separate opaque white stripe. The shader supplies
                // the optical rim. A subtle outline is only the no-texture fallback.
                if (!drawn && opacity>0f) {
                    val clip=canvas.save()
                    try {
                        canvas.clipRect(0f,h-radius-12f*d,w.toFloat(),h.toFloat())
                        edgePaint.style=Paint.Style.STROKE
                        edgePaint.strokeWidth=.7f*d
                        edgePaint.color=Color.argb((45f*opacity).toInt(),255,255,255)
                        canvas.drawPath(shape,edgePaint)
                    } finally {canvas.restoreToCount(clip)}
                }
                drawMovingPill(canvas,shift)
                if (!reported || glassStatus != drawn) {
                    reported = true; glassStatus = drawn
                    Log.i(TAG,"Cover drawn: optical=$drawn texture=${f != null} wallpaperReady=${body != null} wallpaperAlpha=$wallpaperAlpha")
                }
            } finally { canvas.restoreToCount(save) }
        }
        fun release() {
            body?.discardDisplayList(); body = null
            Guard.run("$TAG.release",Unit) { lens?.clearTexture() }
            lens = null; frame = null
            Guard.run("$TAG.pillRelease",Unit) { pillLens?.clearTexture() }
            pillLens=null;lockFrame=null
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
