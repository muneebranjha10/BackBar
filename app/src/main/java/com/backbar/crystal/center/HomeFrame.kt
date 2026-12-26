package com.backbar.crystal.center

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.*
import android.view.WindowManager
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** A single transient view-tree bitmap sent only to the same user's SystemUI.
 * No display capture, app windows, notification content or disk cache. */
internal object HomeFrame {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var current = WeakReference<Activity>(null)
    @Volatile private var systemUi = -1

    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.GLASS_CENTER,false)

    private fun frame(): Bitmap? {
        val a = current.get() ?: return null
        val root = a.window.decorView
        val km = a.getSystemService(KeyguardManager::class.java) ?: return null
        if (!enabled() || km.isKeyguardLocked || km.isDeviceLocked || a.isDestroyed || a.isFinishing ||
            !root.isShown || !root.isAttachedToWindow || root.display?.displayId != 0 ||
            root.width <= 0 || root.height <= root.width ||
            a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return null
        val factor = minOf(1f, 1080f / root.height)
        val image = Bitmap.createBitmap((factor*root.width).toInt(),(factor*root.height).toInt(),Bitmap.Config.ARGB_8888)
        root.draw(Canvas(image).apply { scale(factor,factor) })
        return image
    }

    private val endpoint = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != 1 || reply == null || systemUi < 0 || Binder.getCallingUid() != systemUi) return false
            val task = FutureTask<Bitmap?> { runCatching { frame() }.getOrNull() }
            main.post(task)
            val result = runCatching { task.get(110, TimeUnit.MILLISECONDS) }.getOrNull()
            main.removeCallbacks(task)
            reply.writeTypedObject(result,0)
            return true
        }
    }

    private fun publish(a: Activity) {
        if (!enabled()) return
        val app = a.applicationContext
        worker.execute {
            runCatching {
                systemUi = app.packageManager.getApplicationInfo("com.android.systemui",0).uid
                app.contentResolver.call(PrefsContract.BASE_URI,"register_home_frame",null,
                    Bundle().apply { putBinder("home",endpoint) })
            }
        }
    }

    fun install() {
        Activity::class.java.hookAllAfter("onResume") { chain,_ ->
            val a = chain.thisObject as? Activity ?: return@hookAllAfter
            if (a.intent?.hasCategory(Intent.CATEGORY_HOME) == true || a.javaClass.simpleName.endsWith("Launcher")) {
                current = WeakReference(a)
                publish(a)
            }
        }
        Activity::class.java.hookAllAfter("onPause") { chain,_ ->
            if (current.get() === chain.thisObject) current.clear()
        }
        ModulePrefs.addListener { main.post { current.get()?.let(::publish) } }
    }
}
