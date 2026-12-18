package com.backbar.crystal.xposed.bixby

import android.app.Activity
import android.app.BroadcastOptions
import android.content.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.assistant.BixbyRefraction
import com.backbar.crystal.assistant.BixbyMotion
import com.backbar.crystal.assistant.Stage
import com.backbar.crystal.data.source.ReportContract
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs

/** Short, sender-verified optical leases. Only send the public shell geometry. */
internal object HomeLens {
    private const val ACTION = "com.backbar.crystal.action.BIXBY_LENS_V2"
    private const val HOME = "com.sec.android.app.launcher"
    private const val EXPIRY = 2250L
    private var current: Binding? = null

    fun send(context: Context, stage: Stage, now: Long, top: Int = 0,
             height: Float = .52f, cardTop: Int = 0, width: Float = .94f, detached: Boolean = false,
             cancel: Boolean = false, centerX: Int = 0, unit: Int = 0) {
        runCatching {
            val intent = Intent(ACTION).setPackage(HOME)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("stage",stage.name).putExtra("at",now).putExtra("top",top)
                .putExtra("centerX",centerX).putExtra("unit",unit)
                .putExtra("width",width).putExtra("detached",detached).putExtra("cancel",cancel)
                .putExtra("height",height).putExtra("cardTop",cardTop)
            val opts = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
            context.sendOrderedBroadcast(intent,null,opts,null,null,0,null,null)
        }
    }

    fun install() {
        val launcher = HookEnv.findClass("com.sec.android.app.launcher.Launcher") ?: return
        launcher.hookAllAfter("onStart") { chain,_ ->
            val activity = chain.thisObject as? Activity ?: return@hookAllAfter
            runCatching {
                current?.close()
                current = Binding(activity).also { it.register() }
            }
        }
        listOf("onStop","onDestroy").forEach { name ->
            launcher.hookAllAfter(name) { chain,_ ->
                current?.takeIf { it.activity === chain.thisObject }?.close()
            }
        }
        ModulePrefs.addListener { if (!BixbyGlass.enabled()) current?.reset() }
    }

    private class Binding(val activity: Activity) : BroadcastReceiver() {
        private var lens: BixbyRefraction? = null
        private val main = Handler(Looper.getMainLooper())
        private val expire = Runnable { reset() }
        private var last = -1L
        fun register() {
            activity.registerReceiver(this,IntentFilter(ACTION),Context.RECEIVER_EXPORTED)
        }
        override fun onReceive(context: Context, intent: Intent) {
            if (this !== current || intent.action != ACTION) return
            runCatching {
                if (sentFromPackage != ReportContract.BIXBY ||
                    sentFromUid != activity.packageManager.getPackageUid(ReportContract.BIXBY,0)) return
                val at = intent.getLongExtra("at",-1L)
                if (at < last || SystemClock.uptimeMillis()-at !in 0L..EXPIRY) return
                last = at
                if (!BixbyGlass.enabled() || intent.getBooleanExtra("cancel",false)) return reset()
                val stage = Stage.entries.firstOrNull { it.name == intent.getStringExtra("stage") } ?: return reset()
                val on = stage != Stage.CLOSED
                if (on && lens == null) {
                    val content = activity.findViewById<View>(android.R.id.content) ?: return
                    lens = BixbyRefraction(content)
                }
                val top = intent.getIntExtra("top",0).coerceIn(0,activity.window.decorView.width/4)
                val height = intent.getFloatExtra("height",.52f)
                if (!height.isFinite() || height !in .29f..1.12f) return reset()
                val cardTop = intent.getIntExtra("cardTop",0).coerceIn(0,activity.window.decorView.width/4)
                val width = intent.getFloatExtra("width",.94f)
                if (!width.isFinite() || width !in .94f..3.2f) return reset()
                val decor = activity.window.decorView
                val short = BixbyMotion.unit(decor.width,decor.height)
                val centerX = intent.getIntExtra("centerX",0)
                val unit = intent.getIntExtra("unit",0)
                if (on && (centerX !in 1 until decor.width || unit !in (short*2/3)..(short*11/10))) return reset()
                lens?.show(stage,at,top,height,cardTop,width,intent.getBooleanExtra("detached",false),
                    centerX,unit)
                main.removeCallbacks(expire)
                main.postDelayed(expire,if (on) EXPIRY else BixbyMotion.MAX_CLOSE+80L)
            }.onFailure { reset() }
        }
        fun reset() {
            main.removeCallbacks(expire)
            lens?.clear()
            lens = null
        }
        fun close() {
            reset()
            if (current === this) current = null
            runCatching { activity.unregisterReceiver(this) }
        }
    }
}
