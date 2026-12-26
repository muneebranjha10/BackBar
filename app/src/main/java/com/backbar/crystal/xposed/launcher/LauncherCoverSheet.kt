package com.backbar.crystal.xposed.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.app.WallpaperManager
import com.backbar.crystal.xposed.hook.openHostWallpaper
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
import android.view.animation.LinearInterpolator
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.CoverClockDesign
import com.backbar.crystal.data.source.CoverClockPack
import com.backbar.crystal.ui.components.CoverClockRenderer
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.navbar.PillGeometry
import com.backbar.crystal.xposed.navbar.SwipeGlassSheet
import com.backbar.crystal.xposed.navbar.SwipeSheetGeometry
import com.backbar.crystal.xposed.navbar.SwipeCornerProfile
import android.view.RoundedCorner
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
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
    private var resumed: WeakReference<Activity>? = null
    private var cachedHome: WeakReference<View>? = null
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
    private var stackTouch = false
    private var receivingDown = false
    private var abortedCoverDrag = false
    private var workspaceClass: Class<*>? = null
    private var remoteGesture = -1L
    private var remoteStartFraction = 0f
    private var remoteStartWallpaperAlpha = 0f
    private var remoteLast = 0L
    private val remoteTimeout = Runnable {
        if(remoteGesture>=0L) { HomeCoverReceiver.cancelGesture();remoteGesture=-1L; settle(0f); updateRemoteReady() }
    }
    private var revealPrepared = false
    private var hidePrepared = false
    private var poseAttempted = false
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
    private var softWallpaper: Bitmap? = null
    private var lockWallpaperStamp = -1L
    private var lockWallpaperBusy = false
    private var lockWallpaperAttempt = -10000L
    private data class NativeClock(val image: Bitmap,val rect: FloatArray,val minute: Long,val revision:Long)
    private var nativeClock: NativeClock? = null
    private var importedClock:CoverClockPack.Design?=null
    private var importedClockBusy=false
    private var importedClockRevision:Pair<Long,Long>?=null
    private var importedClockAttempt=-10000L
    private var clockBusy = false
    private var clockGeneration = 0
    private var clockAttempt = -10000L
    private val clockWorker = Executors.newSingleThreadExecutor()
    private val stackWorker = Executors.newSingleThreadExecutor()
    private val refreshClock = object : Runnable {
        override fun run() {
            val a = host?.get() ?: return
            if (!enabled()) return
            Guard.run("$TAG.clockTick", Unit) {
                val current = cover
                if (current != null) {
                    if (!eligible(a)) { clear(); return@run }
                    current.stack.refresh()
                    requestClock(a)
                    requestImportedClock(a)
                    current.invalidateSelf()
                    a.window.decorView.postInvalidateOnAnimation()
                    requestLockWallpaper(a)
                }
                updateRemoteReady()
                HomeCoverReceiver.register(a)
            }
            if (host?.get() === a && enabled()) main.postDelayed(this,1000L)
        }
    }
    private fun requestClock(a: Activity) {
        if (ModulePrefs.float(PrefKeys.COVER_CLOCK_STYLE,0f).toInt()!=0 ||
            clockBusy || android.os.SystemClock.uptimeMillis()-clockAttempt<1000L) return
        clockAttempt=android.os.SystemClock.uptimeMillis()
        clockBusy=true
        val token=clockGeneration
        val previous=nativeClock?.revision ?: -1L
        clockWorker.execute {
            val result=runCatching {
                val bundle=a.contentResolver.call(PrefsContract.BASE_URI,"read_native_clock",previous.toString(),null) ?: return@runCatching null
                val png=bundle.getByteArray("png") ?: return@runCatching null
                val rect=bundle.getFloatArray("rect") ?: return@runCatching null
                val stamp=bundle.getLong("minute",-1L)
                if (png.size>450000 || rect.size!=4 || stamp!=System.currentTimeMillis()/60000L) return@runCatching null
                val revision=bundle.getLong("revision",stamp)
                if(revision==previous)return@runCatching null
                BitmapFactory.decodeByteArray(png,0,png.size)?.let { NativeClock(it,rect,stamp,revision) }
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
                val frame=a.contentResolver.call(PrefsContract.BASE_URI,"read_cover_wallpaper",previous.toString(),null) ?: return@runCatching null
                val stamp=frame.getLong("stamp",-1L)
                if(stamp==previous || stamp<0L) return@runCatching null
                val jpeg=frame.getByteArray("jpeg") ?: return@runCatching null
                if(jpeg.size !in 1..720000) return@runCatching null
                BitmapFactory.decodeByteArray(jpeg,0,jpeg.size)?.let { bitmap ->
                    // A small filtered wallpaper copy gives the cards a frosted center.
                    val softened = runCatching {
                        val scale = minOf(1f, 72f / maxOf(bitmap.width, bitmap.height))
                        Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * scale).roundToInt()),
                            maxOf(1, (bitmap.height * scale).roundToInt()), true)
                    }.getOrNull()
                    Triple(bitmap, stamp, softened)
                }
            }.getOrNull()
            main.post {
                lockWallpaperBusy=false
                if(token!=clockGeneration || host?.get()!==a || !enabled()) {
                    result?.first?.recycle();return@post
                }
                if(result!=null) {
                    lockWallpaper=result.first
                    softWallpaper=result.third
                    lockWallpaperStamp=result.second
                    cover?.setLockWallpaper(result.first)
                    Log.i(TAG,"Native lock wallpaper received")
                }
            }
        }
    }
    private fun requestImportedClock(a:Activity,force:Boolean=false) {
        if(ModulePrefs.float(PrefKeys.COVER_CLOCK_STYLE,0f).toInt()!=6) {
            importedClock=null;importedClockRevision=null;return
        }
        val now=android.os.SystemClock.uptimeMillis()
        if(importedClockBusy || (!force && now-importedClockAttempt<2000L))return
        importedClockAttempt=now;importedClockBusy=true
        val token=clockGeneration
        val previous=importedClockRevision
        clockWorker.execute {
            val result=runCatching {
                val info=a.contentResolver.call(PrefsContract.BASE_URI,"cover_clock_pack_info",null,null)
                    ?: error("Clock pack metadata unavailable")
                if(!info.getBoolean("present")) return@runCatching Pair<Pair<Long,Long>?,CoverClockPack.Design?>(null,null)
                val revision=info.getLong("modified") to info.getLong("length")
                if(revision==previous && !force)return@runCatching null
                val design=a.contentResolver.openInputStream(PrefsContract.COVER_CLOCK_PACK_URI)
                    ?.use {CoverClockPack.read(it)} ?: error("Cannot open clock font")
                revision to design
            }
            main.post {
                importedClockBusy=false
                if(token!=clockGeneration || host?.get()!==a || !enabled() ||
                    ModulePrefs.float(PrefKeys.COVER_CLOCK_STYLE,0f).toInt()!=6)return@post
                result.onSuccess {next ->
                    if(next!=null) {
                        importedClockRevision=next.first;importedClock=next.second
                        Log.i(TAG,"Imported clock font applied: "+(next.second?.name ?: "none"))
                        cover?.invalidateSelf();a.window.decorView.postInvalidateOnAnimation()
                    }
                }.onFailure { Log.w(TAG,"Imported clock font unavailable: "+it.javaClass.simpleName) }
            }
        }
    }
    private fun startClock(a: Activity) {
        main.removeCallbacks(refreshClock)
        main.postDelayed(refreshClock,1000L)
        updateRemoteReady()
        HomeCoverReceiver.register(a)
        Guard.run("$TAG.assets", Unit) {
            requestClock(a)
            requestImportedClock(a)
            requestLockWallpaper(a)
        }
    }
    private val back = OnBackInvokedCallback { closeAnimated() }
    private var backRegistered = false

    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)

    private fun stackEnabled() = enabled() && ModulePrefs.boolean(PrefKeys.IOS_NOTIFICATION_CENTER, false) &&
        ModulePrefs.boolean(PrefKeys.STACK_NOTIFICATIONS, false)

    private fun showNotifications(a: Activity) {
        settle(0f) {
            if (host?.get() === a && eligible(a)) openPanel(a)
        }
    }

    private fun openPanel(a: Activity) {
        runCatching {
            val service = a.getSystemService("statusbar") ?: error("No status bar")
            val open = service.javaClass.findMethod("expandNotificationsPanel") { it.parameterCount == 0 }
                ?: error("No panel method")
            open.invoke(service)
        }.onFailure {
            android.widget.Toast.makeText(a, "Swipe down from the status bar to open notifications",
                android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun install() {
        val type = HookEnv.findClass(ACTIVITY) ?: Activity::class.java
        val workspaceType = HookEnv.findClass(WORKSPACE)
        fun launcher(a: Activity): Boolean =
            a.packageName == "com.sec.android.app.launcher" && type.isInstance(a) &&
                (type != Activity::class.java || a.intent?.hasCategory(android.content.Intent.CATEGORY_HOME) == true)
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
            if (!launcher(a))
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
                    stackTouch = false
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
                    abortedCoverDrag=false
                    if (ownedStream) {
                        val root=a.window.decorView
                        root.getLocationOnScreen(rootXY)
                        stackTouch = initial >= .999f &&
                            cover?.stack?.contains(e.rawX-rootXY[0], e.rawY-rootXY[1]) == true
                        if(cover?.isHandleTouch(e.rawX-rootXY[0],e.rawY-rootXY[1])==true)
                            Log.i(TAG,"Cover handle finger drag started")
                        return@intercept true
                    }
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
                    if(abortedCoverDrag && ownedStream) return@intercept true
                    if (e.pointerCount != 1 || e.getPointerId(0) != pointer) {
                        if (ownedStream) {
                            stackTouch = false
                            abortedCoverDrag=true
                            settle(CoverSheetMotion.cancelTarget(initial))
                            return@intercept true
                        }
                        candidate = false
                        return@intercept chain.proceed()
                    }
                    if (stackTouch) {
                        if (cover?.stack?.dismisses(e.rawX - downX, e.rawY - downY) != true)
                            return@intercept true
                        stackTouch = false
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
                    if (ownedStream) {
                        stackTouch = false
                        abortedCoverDrag=true
                        settle(CoverSheetMotion.cancelTarget(initial))
                        true
                    } else { candidate = false; chain.proceed() }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!ownedStream) {
                        if (candidate) report("Gesture ended before downward cover activation: dx=${(e.rawX-downX).toInt()} dy=${(e.rawY-downY).toInt()}")
                        candidate = false
                        recycleTracker()
                        return@intercept chain.proceed()
                    }
                    if (stackTouch && e.actionMasked == MotionEvent.ACTION_UP &&
                        cover?.stack?.dismisses(e.rawX - downX, e.rawY - downY) == true) stackTouch = false
                    if (stackTouch) {
                        stackTouch = false
                        dragging = false
                        candidate = false
                        ownedStream = false
                        recycleTracker()
                        if (e.actionMasked == MotionEvent.ACTION_UP && e.pointerCount == 1 && e.getPointerId(0) == pointer) {
                            Guard.run("$TAG.stackTouch", Unit) {
                                if (cover?.stack?.releaseTouch(downY-rootXY[1], e.rawX-downX, e.rawY-downY) == true)
                                    showNotifications(a)
                            }
                        }
                        return@intercept true
                    }
                    tracker?.addMovement(e)
                    tracker?.computeCurrentVelocity(1000)
                    val velocity = tracker?.yVelocity ?: 0f
                    // Apply the final finger coordinate before settling. A
                    // cancellation (including Android taking a system gesture)
                    // restores the starting endpoint instead of auto-closing.
                    if(!abortedCoverDrag && e.actionMasked==MotionEvent.ACTION_UP &&
                        e.pointerCount==1 && e.getPointerId(0)==pointer) {
                        val last=CoverSheetMotion.progress(initial,e.rawY-downY,a.window.decorView.height.toFloat())
                        moveCover(last,CoverSheetMotion.dragWallpaperAlpha(initial,initialWallpaperAlpha,last))
                    }
                    val f = cover?.fraction ?: 0f
                    val target = if (abortedCoverDrag || e.actionMasked == MotionEvent.ACTION_CANCEL)
                        CoverSheetMotion.cancelTarget(initial)
                        else CoverSheetMotion.releaseTarget(initial, f, velocity,
                            a.window.decorView.height.toFloat(), a.resources.displayMetrics.density)
                    abortedCoverDrag=false
                    dragging = false
                    candidate = false
                    ownedStream = false
                    recycleTracker()
                    settle(target,if(e.actionMasked==MotionEvent.ACTION_UP) velocity else 0f)
                    true
                }
                else -> if (ownedStream) true else chain.proceed()
            }
        }
        // One UI moves these callbacks between Launcher and its base class.
        // Resolve inherited implementations too, and only act on the Home activity.
        fun onHost(name: String, argument: Class<*>? = null, block: (Activity, Any?) -> Unit) {
            type.findMethod(name) {
                if (argument == null) it.parameterCount == 0
                else it.parameterCount == 1 && it.parameterTypes[0] == argument
            }?.intercept { chain ->
                val result = chain.proceed()
                val a = chain.thisObject as? Activity
                if (a != null && launcher(a)) Guard.run("$TAG.$name", Unit) {
                    block(a, chain.args.firstOrNull())
                }
                result
            }
        }
        for (name in listOf("onPause", "onDestroy")) onHost(name) { a, _ ->
            if (resumed?.get() === a) resumed = null
            if (host?.get() === a) clear()
        }
        onHost("onConfigurationChanged", android.content.res.Configuration::class.java) { a, _ ->
            if (host?.get() === a) clear()
            a.window.decorView.post { if (resumed?.get() === a) activate(a) }
        }
        onHost("onWindowFocusChanged", Boolean::class.javaPrimitiveType) { a, focused ->
            if (focused == true) {
                resumed = WeakReference(a)
                activate(a)
            } else if (host?.get() === a) clear()
        }
        onHost("onResume") { a, _ ->
            resumed = WeakReference(a)
            activate(a)
        }
        ModulePrefs.addListener { key ->
            main.post {
                if (!enabled()) clear()
                else if (host?.get() == null) resumed?.get()?.let { activate(it) }
                else if(key==null || key.startsWith("cover_clock_")) {
                    cover?.refreshClockDesign()
                    host?.get()?.let { requestImportedClock(it,true) }
                }
                else if (key == PrefKeys.HOME_COVER_GLASS || key == PrefKeys.ENABLED)
                    host?.get()?.let { loadWallpaper(it) }
                cover?.stack?.refresh()
            }
        }
        Log.i(TAG,"Installed launcher dispatch=${handle != null}, workspace hooks=$workspaceHooks")
    }

    private fun activate(a: Activity) {
        if (!enabled() || a.isFinishing || a.isDestroyed) return
        if (host?.get() !== a) {
            clear()
            host = WeakReference(a)
            loadWallpaper(a)
        }
        startClock(a)
        // The first layout can follow resume/focus by a frame.
        a.window.decorView.postOnAnimation {
            if (host?.get() === a) Guard.run("$TAG.ready", Unit) { updateRemoteReady() }
        }
    }

    private fun updateRemoteReady() {
        val a = host?.get()
        HomeCoverReceiver.ready = cover == null && remoteGesture < 0L &&
            enabled() && a != null && eligible(a) && visibleHome(a.window.decorView)
    }

    private fun visibleHome(root: View): Boolean = runCatching {
        val cached = cachedHome?.get()
        if (cached != null && cached.rootView === root && normalHome(cached)) return@runCatching true
        val found = findHomeAt(root, workspaceClass, null, null)
        cachedHome = found?.let { WeakReference(it) }
        found != null
    }.getOrDefault(false)

    // Receive only visual gesture progress from the verified SystemUI status
    // bar. No MotionEvent injection, keyguard state changes or unlock calls.
    fun remoteStart(id:Long,delta:Float) {
        val a=host?.get() ?: run {HomeCoverReceiver.cancelGesture();return}
        if (!enabled() || !eligible(a) || remoteGesture >= 0L || cover != null ||
            !visibleHome(a.window.decorView)) {
            HomeCoverReceiver.cancelGesture()
            return
        }
        if(!Guard.run("$TAG.remoteAttach",false) { attach(a) }) {
            report("Status-bar cover attach failed")
            HomeCoverReceiver.cancelGesture()
            updateRemoteReady()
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
        main.postDelayed(remoteTimeout,30000L)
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
        val target=if(cancel) 0f else CoverSheetMotion.releaseTarget(remoteStartFraction,
            cover?.fraction ?: 0f, velocity, a.window.decorView.height.toFloat(), a.resources.displayMetrics.density)
        settle(target,if(cancel) 0f else velocity)
        updateRemoteReady()
        Log.i(TAG,"Status-bar cover settled target=$target")
    }

    private fun workspaceView(v: View, type: Class<*>?): Boolean {
        if (type?.isInstance(v) == true) return true
        if (v !is ViewGroup || v.width < v.rootView.width * .65f || v.height < v.rootView.height * .35f)
            return false
        val name = v.javaClass.simpleName
        if (name == "WorkspaceContainer" || name == "WorkspaceView" || name == "Workspace") return true
        if (v.id == View.NO_ID) return false
        return when (runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull()) {
            "workspace", "workspace_container", "workspace_view" -> true
            else -> false
        }
    }

    // When a vendor renames the view-model, require a large, unobstructed Home
    // workspace. An explicit non-Home model state always takes precedence.
    private fun normalHome(v: View): Boolean {
        val root = v.rootView
        if (!v.isShown || !v.isAttachedToWindow || v.display?.displayId != 0 ||
            v.alpha < .9f || !v.getGlobalVisibleRect(hitRect) ||
            hitRect.width() < root.width * .65f || hitRect.height() < root.height * .35f) return false
        val model = v.field("b")?.takeIf { it.javaClass.simpleName.contains("WorkspaceViewModel") }
            ?: runCatching {
                generateSequence(v.javaClass as Class<*>?) { it.superclass }
                    .flatMap { it.declaredFields.asSequence() }
                    .firstOrNull { it.type.simpleName.contains("WorkspaceViewModel") }
                    ?.let { it.isAccessible = true; it.get(v) }
            }.getOrNull()
        val raw = model.call("getCurrentState")
        val screen = raw.call("getScreenName") ?: raw.call("getValue").call("getScreenName")
        val name = when (screen) {
            is Enum<*> -> screen.name
            is String -> screen
            else -> null
        }
        if (name != null) return name.equals("HOME", ignoreCase = true)
        if (v.scaleX < .95f || v.scaleY < .95f) return false
        if (root.findFocus() is android.widget.EditText) return false
        var child = v
        while (true) {
            val group = child.parent as? ViewGroup ?: break
            if (group.alpha < .9f || group.scaleX < .95f || group.scaleY < .95f) return false
            for (i in group.indexOfChild(child) + 1 until group.childCount) {
                val sibling = group.getChildAt(i)
                if (sibling.visibility != View.VISIBLE || sibling.alpha < .1f ||
                    sibling.width <= 0 || sibling.height <= 0) continue
                val label = sibling.javaClass.simpleName
                if ((label.contains("AllApps") || label.contains("AppsContainer") ||
                        label.contains("Finder") || label.contains("Overview") ||
                        label.contains("EditMode") || label.contains("FolderView") ||
                        label.contains("QuickOption") || label.contains("Popup")) &&
                    sibling.getGlobalVisibleRect(hitRect)) return false
            }
            child = group
        }
        return true
    }

    private fun findHomeAt(v: View, workspaceType: Class<*>?, x: Float?, y: Float?): View? {
        if (v !is ViewGroup || v.visibility != View.VISIBLE || v.alpha <= 0f ||
            v.width <= 0 || v.height <= 0) return null
        if (workspaceView(v, workspaceType)) {
            if (!normalHome(v)) return null
            if (x == null || y == null) return v
            v.getLocationOnScreen(rootXY)
            return v.takeIf { x >= rootXY[0] && x < rootXY[0] + v.width &&
                y >= rootXY[1] && y < rootXY[1] + v.height }
        }
        for (i in v.childCount-1 downTo 0) {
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
                wm.openHostWallpaper(WallpaperManager.FLAG_SYSTEM)?.use { fd ->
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
                if(result!=null) {wallpaper = result;cover?.updateBackdrop(result)}
            }
        }
    }

    private fun attach(a: Activity): Boolean {
        if (cover != null) return true
        if (!eligible(a)) return false
        val root = a.window.decorView
        startClock(a)
        // The real workspace remains visible. Sample wallpaper only, not a
        // rasterized copy of its icons, which caused doubled/warped app icons.
        val image = wallpaper
        lastBackdropAt = android.os.SystemClock.uptimeMillis()
        val drawable = Cover(root,image,lockWallpaper)
        drawable.setBounds(0,0,root.width,root.height)
        root.overlay.add(drawable)
        cover = drawable
        HomeCoverReceiver.ready = false
        Guard.run("$TAG.stackLoad", Unit) { drawable.stack.refresh() }
        poseAttempted = false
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
        if(alpha>=.92f) return
        val now=android.os.SystemClock.uptimeMillis()
        // Keep captures off the 120Hz geometry path. New immutable-in-use
        // bitmap each time; do not recycle a frame still held by RenderThread.
        if(now-lastBackdropAt<80L) return
        lastBackdropAt=now
        val a=host?.get() ?: return
        if(!eligible(a)) return
        captureOwnWindow(a.window.decorView,wallpaper,640f)?.let(c::updateBackdrop)
    }

    private fun moveCover(f: Float, wallpaperAlpha: Float) {
        val c=cover ?: return
        // Only a fully opened sheet can start the Home arrival. Reversing a
        // drag scrubs back along the same timeline, including the spring tail.
        val root = host?.get()?.window?.decorView
        if (root != null && !poseAttempted && ValueAnimator.areAnimatorsEnabled()) {
            if (fullyOpened && f < 1f) {
                poseAttempted = true
                revealPrepared = Guard.run("$TAG.reveal", false) { FluidUnlock.beginCoverReveal(root) }
            } else if (!fullyOpened && wallpaperAlpha > 0f) {
                poseAttempted = true
                hidePrepared = Guard.run("$TAG.coverPose", false) { FluidUnlock.beginCoverHide(root) }
            }
        }
        Guard.run("$TAG.coverPoseFrame", Unit) {
            if (revealPrepared) FluidUnlock.updateCoverReveal(f)
            else if (hidePrepared) FluidUnlock.updateCoverPose(wallpaperAlpha)
        }
        c.move(f,wallpaperAlpha)
        HomeCoverReceiver.publishPill(f>.005f && c.hasMovingPill())
    }

    fun invalidateCoverPill() { cover?.invalidateSelf();host?.get()?.window?.decorView?.postInvalidateOnAnimation() }

    private fun closeAnimated() { settle(0f) }
    private fun settle(target: Float, velocity: Float = 0f, afterClose: (() -> Unit)? = null) {
        val c = cover ?: return
        cancelAnimator()
        val startFraction=c.fraction
        val startAlpha=c.wallpaperAlpha
        val distance=target-startFraction
        val settleDuration = if (abs(distance) < .001f) 0L
            else CoverSheetMotion.releaseDuration(distance)
        val height=host?.get()?.window?.decorView?.height?.toFloat() ?: 1f
        val anim=ValueAnimator.ofFloat(0f,1f).apply {
            duration=settleDuration
            interpolator=LinearInterpolator()
        }
        animator = anim
        Log.i(TAG,"Cover release target=$target wallpaperStart=$startAlpha")
        anim.addUpdateListener {
            if (animator === anim) {
                val p=CoverSheetMotion.releaseProgress(it.animatedValue as Float,distance,velocity,height,settleDuration)
                val next=startFraction+(target-startFraction)*p
                moveCover(next,CoverSheetMotion.wallpaperAt(next))
            }
        }
        anim.addListener(object: AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (animator !== anim) return
                animator = null
                if (target == 0f) {
                    val finishReveal = revealPrepared
                    removeCover(keepReveal = finishReveal)
                    if (finishReveal) FluidUnlock.completeCoverReveal()
                    updateRemoteReady()
                    afterClose?.invoke()
                } else {
                    c.move(1f,1f)
                    HomeCoverReceiver.publishPill(c.hasMovingPill())
                    fullyOpened = true
                    poseAttempted = false
                    Guard.run("$TAG.stackOpen", Unit) { c.stack.refresh() }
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
        HomeCoverReceiver.publishPill(false)
        fullyOpened = false
        revealPrepared = false
        hidePrepared = false
        if (!keepReveal) FluidUnlock.cancelCoverReveal()
        if (backRegistered) runCatching { a?.onBackInvokedDispatcher?.unregisterOnBackInvokedCallback(back) }
        backRegistered = false
    }
    private fun clear() {
        HomeCoverReceiver.ready=false
        HomeCoverReceiver.cancelGesture()
        remoteGesture=-1L
        main.removeCallbacks(remoteTimeout)
        cancelAnimator()
        removeCover()
        recycleTracker()
        workspace = null
        cachedHome = null
        stackTouch = false
        candidate = false; dragging = false; ownedStream = false; receivingDown = false; abortedCoverDrag=false
        wallpaperEpoch++
        // Launcher lifecycle/focus changes are not wallpaper changes.
        // Keep same-user in-memory assets across focus loss, but discard
        // them if the user switches the feature off.
        main.removeCallbacks(refreshClock)
        clockGeneration++
        if (!enabled()) {
            wallpaper=null
            nativeClock=null
            importedClock=null
            importedClockRevision=null
            lockWallpaper=null
            softWallpaper=null
            lockWallpaperStamp=-1L
        }
        lockWallpaperAttempt = -10000L
        clockAttempt = -10000L
        host = null
    }

    private class Cover(root: View,image: Bitmap?,wallpaper: Bitmap?) : Drawable() {
        private val owner = WeakReference(root)
        val stack = HomeNotificationStack(root, stackWorker, ::stackEnabled) {
            invalidateSelf()
            owner.get()?.postInvalidateOnAnimation()
        }
        private val w = root.width
        private val h = root.height
        private val d = root.resources.displayMetrics.density
        private val radius = SwipeSheetGeometry.radius(w.toFloat(),h.toFloat(),d,
            root.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.toFloat() ?: 0f)
        private val shape = Path().apply { SwipeCornerProfile.path(this,RectF(0f,0f,w.toFloat(),h.toFloat()),radius) }
        private val swipeGlass = SwipeGlassSheet(root)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val xy = IntArray(2)
        private fun wallpaperFrame(bitmap:Bitmap):BackdropFrame {
            val scale=maxOf(w.toFloat()/bitmap.width,h.toFloat()/bitmap.height)
            val bw=(bitmap.width*scale).roundToInt().coerceAtLeast(w)
            val bh=(bitmap.height*scale).roundToInt().coerceAtLeast(h)
            val left=(w-bw)/2;val top=(h-bh)/2
            return BackdropFrame(bitmap,Rect(left,top,left+bw,top+bh),bitmap.width.toFloat()/bw)
        }
        private var frame = image?.let(::wallpaperFrame)
        private var body: RenderNode? = null
        private var lockFrame: BackdropFrame? = null
        private val pillRect = RectF()
        private val nativeClockRect = RectF()
        private val customClock=CoverClockRenderer()
        private val clockGlass=com.backbar.crystal.xposed.glass.ClockGlassMaterial()
        private var design=CoverClockDesign.of(0f,19f,19f,0f)
        private fun refreshDesign() {
            design=CoverClockDesign.of(ModulePrefs.float(PrefKeys.COVER_CLOCK_STYLE,0f),
                ModulePrefs.float(PrefKeys.COVER_CLOCK_SIZE,19f),ModulePrefs.float(PrefKeys.COVER_CLOCK_POSITION,19f),
                ModulePrefs.float(PrefKeys.COVER_CLOCK_COLOR,0f))
        }
        fun refreshClockDesign() { refreshDesign();invalidateSelf();owner.get()?.postInvalidateOnAnimation() }
        private val outsideGlass = Path()
        private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val coverNav=com.backbar.crystal.xposed.navbar.CoverNavMaterial()
        private fun vDark(frame:BackdropFrame?,rect:RectF,y:Float):Float {
            val f=frame ?: return 0f
            return runCatching {
                val x=((rect.centerX()-f.screenRect.left)*f.bitmap.width/f.screenRect.width()).toInt().coerceIn(0,f.bitmap.width-1)
                val py=((y+rect.height()/2f-f.screenRect.top)*f.bitmap.height/f.screenRect.height()).toInt().coerceIn(0,f.bitmap.height-1)
                val c=f.bitmap.getPixel(x,py)
                if(.2126f*Color.red(c)+.7152f*Color.green(c)+.0722f*Color.blue(c)>150f) 1f else 0f
            }.getOrDefault(0f)
        }
        private fun coverPillBox(): PillGeometry.Box? {
            val root=owner.get() ?: return null
            val reserved=root.rootWindowInsets?.getInsets(
                WindowInsets.Type.systemGestures() or WindowInsets.Type.mandatorySystemGestures() or
                    WindowInsets.Type.navigationBars())?.bottom ?: (32f*d).roundToInt()
            return PillGeometry.calculateCoverHandle(w,w,h,reserved,d)
        }
        fun isHandleTouch(x:Float,y:Float):Boolean {
            val box=coverPillBox() ?: return false
            val shift=(fraction-1f)*h
            return x>=box.left-16f*d && x<=box.right+16f*d &&
                y>=box.top+shift-24f*d && y<=box.bottom+shift+8f*d
        }
        fun hasMovingPill()=showPill && coverPillBox()!=null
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
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * d
            color = Color.WHITE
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
            refreshDesign()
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
                lockFrame=BackdropFrame(bitmap,Rect(left,top,left+bw,top+bh),bitmap.width.toFloat()/bw, blurred=softWallpaper)
                invalidateSelf()
                owner.get()?.postInvalidateOnAnimation()
            }
        }
        fun hasLockWallpaper(): Boolean = body!=null
        fun updateBackdrop(bitmap:Bitmap) {
            if(bitmap.isRecycled) return
            frame=wallpaperFrame(bitmap)
            invalidateSelf();owner.get()?.postInvalidateOnAnimation()
        }
        private fun drawMovingPill(canvas:Canvas,shift:Float) {
            if(!showPill || !HomeCoverReceiver.pillGranted()) return
            val box=coverPillBox() ?: return
            pillRect.set(box.left,box.top,box.right,box.bottom)
            val useLock=wallpaperAlpha>=.98f && lockFrame!=null
            val texture=if(useLock) lockFrame else frame
            val textureY=if(useLock) pillRect.top else pillRect.top+shift
            if(!coverNav.draw(canvas,pillRect,texture,textureY,vDark(texture,pillRect,textureY))) {
                val pr=pillRect.height()*.5f
                pillPaint.style=Paint.Style.FILL; pillPaint.color=Color.WHITE
                canvas.drawRoundRect(pillRect,pr,pr,pillPaint)
                pillPaint.style=Paint.Style.STROKE
                pillPaint.strokeWidth=maxOf(1f,pillRect.height()*.08f)
                pillPaint.color=0x66000000
                canvas.drawRoundRect(pillRect,pr,pr,pillPaint)
            }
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
            // Only the exposed portion of Home receives the outside shadow.
            val dim=CoverSheetMotion.outsideDim(fraction,if(body!=null)wallpaperAlpha else 0f)
            if(dim>0f) {
                outsideGlass.rewind()
                outsideGlass.addPath(shape,0f,shift)
                val clipped=canvas.save()
                try {
                    canvas.clipOutPath(outsideGlass)
                    dimPaint.color=Color.argb((255f*dim).toInt(),0,0,0)
                    canvas.drawRect(0f,0f,w.toFloat(),h.toFloat(),dimPaint)
                } finally {canvas.restoreToCount(clipped)}
            }
            val save = canvas.save()
            try {
                canvas.translate(0f,shift)
                val inside = canvas.save()
                try {
                    canvas.clipPath(shape)
                    // A translucent gradient keeps the moving sheet visible
                    // when Samsung withholds a wallpaper image or a lens fails.
                    val alpha = if (body != null) wallpaperAlpha else 0f
                    if (alpha < 1f) {
                        val tint = if (body == null) .26f + .74f * wallpaperAlpha
                            else (if (frame == null) .26f else .10f) * (1f - alpha)
                        fallbackBody.alpha = (255f * tint).roundToInt().coerceIn(0, 255)
                        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fallbackBody)
                        if (body == null) {
                            dimPaint.color = Color.argb((62f * wallpaperAlpha).roundToInt(), 0, 0, 0)
                            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), dimPaint)
                        }
                    }
                    if(alpha>0f) {
                        val node=body
                        if(node!=null && canvas.isHardwareAccelerated) {
                            node.alpha=alpha
                            canvas.drawRenderNode(node)
                        } else lockFrame?.let { lock ->
                            paint.shader=null;paint.style=Paint.Style.FILL
                            paint.isFilterBitmap=true;paint.alpha=(alpha*255f).toInt()
                            canvas.drawBitmap(lock.bitmap,null,RectF(lock.screenRect),paint)
                            paint.alpha=255
                        }
                    }
                    // Clock is attached to the moving sheet from the start,
                    // even when wallpaper opacity is exactly zero.
                    // Keep the clock legible against both the light Home
                    // wallpaper and the real lock wallpaper without a duplicate.
                    val clockAlpha=CoverSheetMotion.clockOpacity(fraction)
                    val native=nativeClock?.takeIf { it.minute==System.currentTimeMillis()/60000L && !it.image.isRecycled }
                    fun drawClock(target:Canvas,opacity:Float) {
                        if(design.custom) {
                            customClock.draw(target,v.context,w.toFloat(),h.toFloat(),design,opacity,pack=importedClock)
                        } else if(native!=null) {
                            val r=native.rect
                            nativeClockRect.set(r[0]*w,r[1]*h,r[2]*w,r[3]*h)
                            paint.color=Color.WHITE;paint.style=Paint.Style.FILL;paint.shader=null;paint.isFilterBitmap=true
                            paint.alpha=(255f*opacity).toInt()
                            target.drawBitmap(native.image,null,nativeClockRect,paint)
                            paint.alpha=255
                        } else {
                            datePaint.alpha=(255f*opacity).toInt()
                            clockPaint.alpha=(223f*opacity).toInt()
                            target.drawText(date,w*.5f,84f*d,datePaint)
                            target.drawText(clock,w*.5f,96f*d-clockPaint.ascent(),clockPaint)
                        }
                    }
                    val clockKey=listOf(design,importedClock,native?.revision,
                        System.currentTimeMillis()/60000L,w,h,DateFormat.is24HourFormat(v.context),
                        java.util.Locale.getDefault(),java.util.TimeZone.getDefault().id)
                    val glassClock=Guard.run("$TAG.clockGlass",false) {
                        clockGlass.draw(canvas,w,h,d,shift,alpha,clockAlpha,frame,lockFrame,clockKey) {
                            drawClock(it,1f)
                        }
                    }
                    if(!glassClock)drawClock(canvas,clockAlpha)
                    if (stack.hasItems) Guard.run("$TAG.stackDraw", Unit) {
                        val clockBottom = when {
                            design.custom -> customClock.lastBottom
                            native != null -> native.rect[3] * h
                            else -> 96f * d - clockPaint.ascent() + clockPaint.descent()
                        }
                        stack.draw(canvas, w, h, maxOf(.33f * h, clockBottom),
                            lockFrame.takeIf { alpha > .94f }, clockAlpha)
                    }
                    // This is an unlocked home cover, not a credential UI.
                    // The original pill is drawn after the edge shader so it
                    // remains legible and moves with the same canvas translation.
                } finally { canvas.restoreToCount(inside) }
                val f = frame
                val opacity = CoverSheetMotion.edgeOpacity(fraction,if(body!=null)wallpaperAlpha else 0f)
                val drawn = Guard.run("$TAG.optics", false) {
                    swipeGlass.drawCoverEdge(canvas, f, shift, w, h, opacity)
                }
                if (!drawn && opacity > 0f) {
                    edgePaint.alpha = (164f * opacity).roundToInt()
                    canvas.drawPath(shape, edgePaint)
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
            stack.release()
            swipeGlass.release()
            coverNav.clear()
            clockGlass.clear()
            frame=null;lockFrame=null
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
