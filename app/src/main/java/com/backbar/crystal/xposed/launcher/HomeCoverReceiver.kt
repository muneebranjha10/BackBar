package com.backbar.crystal.xposed.launcher

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.HostApplication
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** Same-user, SystemUI-only local gesture endpoint. No exported activity,
 * synthetic touch injection, screenshot access or authentication capability.
 */
internal object HomeCoverReceiver {
    const val DESCRIPTOR="com.backbar.crystal.HomeCoverGesture"
    const val START=1
    const val MOVE=2
    const val END=3
    const val STATUS=4
    @Volatile var coverVisible=false
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile var ready=false
    @Volatile private var systemUid=-1
    private var lastRegister=-10000L
    private val accepted=AtomicLong(-1L)
    private val receiver=object:Binder() {
        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
            if(code !in START..STATUS) return super.onTransact(code,data,reply,flags)
            if(Binder.getCallingUid()!=systemUid || systemUid<0) throw SecurityException("Not SystemUI")
            data.enforceInterface(DESCRIPTOR)
            if(code==STATUS) {
                reply?.writeNoException()
                reply?.writeInt(if(coverVisible) 1 else 0)
                return true
            }
            val id=data.readLong()
            val delta=data.readFloat()
            if(!delta.isFinite() || id<0L) return false
            when(code) {
                START -> {
                    val ok=ready && accepted.compareAndSet(-1L,id)
                    if(ok) {
                        ready=false
                        main.post { LauncherCoverSheet.remoteStart(id,delta) }
                        main.postDelayed({accepted.compareAndSet(id,-1L)},10000L)
                    }
                    reply?.writeNoException()
                    reply?.writeInt(if(ok)1 else 0)
                }
                MOVE -> if(accepted.get()==id) main.post { LauncherCoverSheet.remoteMove(id,delta) }
                END -> {
                    val velocity=data.readFloat()
                    val cancel=data.readInt()!=0
                    if(accepted.compareAndSet(id,-1L)) main.post {
                        LauncherCoverSheet.remoteEnd(id,delta,if(velocity.isFinite())velocity else 0f,cancel)
                    }
                }
            }
            return true
        }
    }
    fun install() {
        HostApplication.get()?.let { register(it) }
    }
    fun register(context:Context) {
        val now=SystemClock.uptimeMillis()
        if(now-lastRegister<5000L) return
        lastRegister=now
        worker.execute {
            runCatching {
                systemUid=context.packageManager.getApplicationInfo("com.android.systemui",0).uid
                val ok=context.contentResolver.call(PrefsContract.BASE_URI,"register_cover_receiver",null,
                    Bundle().apply { putBinder("receiver",receiver) })?.getBoolean("ok")==true
                if(ok) Log.i("LiquidBarCoverRoute","Launcher gesture receiver registered")
            }.onFailure { Log.i("LiquidBarCoverRoute","Launcher receiver unavailable: ${it.javaClass.simpleName}") }
        }
    }
}
