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
import com.backbar.crystal.xposed.systemui.CoverGestureGate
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
    const val WATCH=5
    const val ACK=6
    const val READY=7
    @Volatile private var coverVisible=false
    @Volatile private var pillEpoch=0L
    @Volatile private var grantUntil=0L
    @Volatile private var listener:android.os.IBinder?=null
    private val grantExpiry=Runnable { LauncherCoverSheet.invalidateCoverPill() }
    fun pillGranted()=coverVisible && SystemClock.uptimeMillis()<grantUntil
    fun publishPill(visible:Boolean) {
        if(coverVisible==visible)return
        coverVisible=visible
        pillEpoch=SystemClock.elapsedRealtimeNanos()
        grantUntil=0L
        LauncherCoverSheet.invalidateCoverPill()
        val target=listener ?: return
        val data=Parcel.obtain()
        try {
            data.writeInterfaceToken(DESCRIPTOR);data.writeLong(pillEpoch);data.writeInt(if(visible)1 else 0)
            target.transact(1,data,null,android.os.IBinder.FLAG_ONEWAY)
        } catch(_:Throwable) { listener=null }
        finally {data.recycle()}
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile var ready=false
    @Volatile private var systemUid=-1
    private var lastRegister=-10000L
    private val accepted=AtomicLong(-1L)
    fun cancelGesture() {accepted.set(-1L)}
    private val receiver=object:Binder() {
        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
            if(code !in START..READY) return super.onTransact(code,data,reply,flags)
            if(Binder.getCallingUid()!=systemUid || systemUid<0) throw SecurityException("Not SystemUI")
            data.enforceInterface(DESCRIPTOR)
            if (code == READY) {
                reply?.writeNoException()
                reply?.writeInt(if (ready && accepted.get() == -1L) 1 else 0)
                return true
            }
            if(code==STATUS) {
                reply?.writeNoException()
                reply?.writeInt(if(coverVisible) 1 else 0)
                reply?.writeLong(pillEpoch)
                return true
            }
            if(code==WATCH) {
                listener=data.readStrongBinder()
                reply?.writeNoException()
                return true
            }
            if(code==ACK) {
                val epoch=data.readLong()
                main.post {
                    if(coverVisible && epoch==pillEpoch) {
                        val was=pillGranted()
                        grantUntil=SystemClock.uptimeMillis()+800L
                        main.removeCallbacks(grantExpiry)
                        main.postDelayed(grantExpiry,810L)
                        if(!was) LauncherCoverSheet.invalidateCoverPill()
                    }
                }
                return true
            }
            val id=data.readLong()
            val delta=data.readFloat()
            if(!delta.isFinite() || id<0L) return false
            when(code) {
                START -> {
                    val ok = ready && CoverGestureGate.fresh(id, SystemClock.uptimeMillis()) && accepted.compareAndSet(-1L,id)
                    if(ok) {
                        ready=false
                        main.post {
                            if (CoverGestureGate.fresh(id, SystemClock.uptimeMillis()))
                                LauncherCoverSheet.remoteStart(id,delta)
                            else accepted.compareAndSet(id, -1L)
                        }
                        // Launcher owns the idle watchdog and clears this token on cancellation.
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
