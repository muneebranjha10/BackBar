package io.github.muneebranjha10.orbitunlock

import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** Visuals in the launcher process only. Leave every system callback intact. */
class OrbitModule : XposedModule() {
    private var process: String? = null
    private var installed = false
    private val ui by lazy { Handler(Looper.getMainLooper()) }
    private var cell: Class<*>? = null
    private var launcher: Class<*>? = null
    private var prefs: SharedPreferences? = null
    private val methods = ConcurrentHashMap.newKeySet<Method>()
    private var session: Session? = null
    private var lastStart = -5000L
    private var foreground = WeakReference<Activity>(null)
    private var registered = false
    private val wake = WakeWindow()
    private val retry = object : Runnable {
        override fun run() {
            if (!wake.active(SystemClock.uptimeMillis())) return
            runCatching { tryHome() }
            if (wake.active(SystemClock.uptimeMillis())) ui.postDelayed(this, 55L)
        }
    }

    private fun clearWake() {
        wake.clear()
        ui.removeCallbacks(retry)
    }
    private var focusRoot = WeakReference<View>(null)
    private val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused && wake.active(SystemClock.uptimeMillis())) runCatching { tryHome() }
    }

    private fun tryHome() {
        val activity = foreground.get() ?: return
        val root = activity.window.decorView
        if (!wake.active(SystemClock.uptimeMillis()) || activity.isFinishing || activity.isDestroyed ||
            !root.isShown || !root.hasWindowFocus() ||
            activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return
        begin(root, 0)
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        ui.post { if (!enabled()) { clearWake(); finish() } }
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) { process = param.processName }

    override fun onPackageReady(param: PackageReadyParam) {
        if (installed || param.packageName != OrbitConfig.HOME ||
            (process != null && process != OrbitConfig.HOME)) return
        installed = true
        val loader = param.classLoader
        cell = runCatching { loader.loadClass("com.honeyspace.ui.common.CellLayout") }.getOrNull()
        launcher = runCatching { loader.loadClass("com.sec.android.app.launcher.Launcher") }.getOrNull()
        ui.post { connect() }
        // Some launcher versions do not expose the vendor animation callback.
        // Observe an already-unlocked Home without replaying on ordinary resume.
        runCatching {
            hook(Activity::class.java.getDeclaredMethod("onResume"))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? Activity)?.let { activity ->
                        runCatching { resumed(activity) }
                    }
                    result
                }
        }
        val stub = runCatching {
            loader.loadClass("com.android.systemui.shared.system.smartspace.ILauncherUnlockAnimationController\$Stub")
        }.getOrNull() ?: return
        for (ctor in stub.declaredConstructors) runCatching {
            hook(ctor).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                chain.thisObject?.javaClass?.let { type -> runCatching { watch(type, stub) } }
                result
            }
        }
    }

    private fun connect() {
        if (prefs != null) return
        runCatching {
            val p = getRemotePreferences(OrbitConfig.GROUP)
            p.registerOnSharedPreferenceChangeListener(listener)
            prefs = p
        }
    }

    private fun enabled(): Boolean = runCatching {
        prefs?.getBoolean(OrbitConfig.ENABLED, false) == true
    }.getOrDefault(false)

    private fun resumed(activity: Activity) {
        if (activity.packageName != OrbitConfig.HOME || activity.display?.displayId != 0) return
        if (activity.intent?.hasCategory(Intent.CATEGORY_HOME) != true &&
            launcher?.isInstance(activity) != true && activity.javaClass.simpleName !in
            setOf("Launcher", "LauncherActivity")) return
        foreground = WeakReference(activity)
        val decor = activity.window.decorView
        if (focusRoot.get() !== decor) {
            focusRoot.get()?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(focusListener)
            decor.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
            focusRoot = WeakReference(decor)
        }
        if (!registered) {
            activity.applicationContext.registerReceiver(receiver, IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
            }, Context.RECEIVER_NOT_EXPORTED)
            registered = true
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                finish()
                lastStart = -5000L
                clearWake()
                return
            }
            if (intent.action != Intent.ACTION_USER_PRESENT) return
            clearWake()
            wake.open(SystemClock.uptimeMillis())
            retry.run()
        }
    }

    private fun watch(type: Class<*>, stub: Class<*>) {
        var owner: Class<*>? = type
        while (owner != null && owner != stub) {
            for (method in owner.declaredMethods) {
                val args = method.parameterTypes
                if (args.size != 3 || args[1] != Long::class.javaPrimitiveType ||
                    args[2] != Long::class.javaPrimitiveType || Modifier.isStatic(method.modifiers)) continue
                val platform = method.name == "playUnlockAnimation" &&
                    args[0] == Boolean::class.javaPrimitiveType && method.returnType == Void.TYPE
                val vendor = View::class.java.isAssignableFrom(args[0])
                if ((!platform && !vendor) || !methods.add(method)) continue
                runCatching {
                    hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                        val first = chain.args.firstOrNull()
                        val view = first as? View
                        val delay = (chain.args.getOrNull(2) as? Long ?: 0L).coerceIn(0L, 1000L)
                        if (view != null || (platform && first == true)) {
                            val start = Runnable {
                                val home = foreground.get()
                                val root = view?.rootView ?: home?.takeUnless {
                                    it.isFinishing || it.isDestroyed
                                }?.window?.decorView ?: return@Runnable
                                if (root.isAttachedToWindow && root.width > 0) begin(root, delay)
                            }
                            if (Looper.myLooper() == Looper.getMainLooper()) start.run() else ui.post(start)
                        }
                        chain.proceed()
                    }
                }.onFailure { methods.remove(method) }
            }
            owner = owner.superclass
        }
    }

    private fun begin(root: View, delay: Long) {
        runCatching {
            connect()
            val now = SystemClock.uptimeMillis()
            if (!enabled() || session != null || now - lastStart < 1450L ||
                !root.isAttachedToWindow || root.display?.displayId != 0 ||
                !ValueAnimator.areAnimatorsEnabled()) return
            val ms = prefs?.getInt(OrbitConfig.SPEED, UnlockFlight.DEFAULT_MS) ?: UnlockFlight.DEFAULT_MS
            val next = Session(root, UnlockFlight.duration(ms.toFloat()))
            session = next
            root.addOnAttachStateChangeListener(next)
            if (delay > 0) ui.postDelayed(next, delay) else next.run()
        }.onFailure {
            finish()
            Log.w("OrbitUnlock", "Skipped an unsupported Home layout", it)
        }
    }

    private fun finish() {
        val old = session ?: return
        session = null
        ui.removeCallbacks(old)
        old.root.removeOnAttachStateChangeListener(old)
        old.animator.removeAllUpdateListeners()
        old.animator.removeAllListeners()
        old.animator.cancel()
        old.grid?.restore()
    }

    private inner class Session(val root: View, val ms: Long) : View.OnAttachStateChangeListener, Runnable {
        var grid: UnlockWorkspace? = null
        val animator = ValueAnimator.ofFloat(0f, 1f)

        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { if (session === this) finish() }

        override fun run() {
            if (session !== this) return
            runCatching { start() }.onFailure {
                finish()
                Log.w("OrbitUnlock", "Skipped an unavailable workspace", it)
            }
        }

        private fun start() {
            // Capture the current page only after the vendor delay has elapsed.
            if (!enabled() || !root.isAttachedToWindow || !root.isShown ||
                !ValueAnimator.areAnimatorsEnabled()) return finish()
            val scene = UnlockWorkspace(root, cell,
                motionTrails = prefs?.getBoolean(OrbitConfig.TRAILS, true) ?: true)
            grid = scene
            if (!scene.prepare()) return finish()
            scene.start()
            clearWake()
            lastStart = SystemClock.uptimeMillis()
            animator.duration = ms
            animator.interpolator = LinearInterpolator()
            animator.addUpdateListener { animation ->
                if (session === this) runCatching { scene.frame(animation.animatedFraction) }
                    .onFailure { finish() }
            }
            animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (session === this@Session) finish()
                }
            })
            animator.start()
        }
    }
}
