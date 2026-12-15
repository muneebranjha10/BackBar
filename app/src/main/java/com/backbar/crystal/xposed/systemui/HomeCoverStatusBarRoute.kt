package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.HostApplication
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.proceedWithArgs
import com.backbar.crystal.xposed.prefs.ModulePrefs
import com.backbar.crystal.xposed.navbar.IosNavBar
import java.util.concurrent.Executors
import kotlin.math.abs

/** Opt-in status-bar route for the unlocked launcher. Right third remains
 * native. If the launcher is not ready, all events follow the stock route.
 */
internal object HomeCoverStatusBarRoute {
    private const val TAG="LiquidBarCoverRoute"
    private const val DESCRIPTOR="com.backbar.crystal.HomeCoverGesture"
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile private var receiver:IBinder?=null
    private var loading=false
    private var lastLookup=-10000L
    private var candidate=false
    private var owned=false
    private var downX=0f
    private var downY=0f
    private var id=-1L
    private var tracker:VelocityTracker?=null
    private fun enabled()=GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)
    private val poll=object:Runnable {
        override fun run() {
            if(!enabled()) {receiver=null;IosNavBar.setHomeCoverDragging(false);return}
            val ctx=HostApplication.get()
            if(ctx!=null && !loading) {
                loading=true
                worker.execute {
                    val now=android.os.SystemClock.uptimeMillis()
                    val existing=receiver?.takeIf {it.isBinderAlive}
                    val found=if(existing==null || now-lastLookup>=1000L) {
                        lastLookup=now
                        runCatching {ctx.contentResolver.call(PrefsContract.BASE_URI,"get_cover_receiver",null,null)?.getBinder("receiver")}.getOrNull()
                    } else existing
                    val visible=runCatching {
                        if(found==null) false else {
                            val data=Parcel.obtain();val reply=Parcel.obtain()
                            try {
                                data.writeInterfaceToken(DESCRIPTOR)
                                if(!found.transact(4,data,reply,0)) false else {reply.readException();reply.readInt()==1}
                            } finally {data.recycle();reply.recycle()}
                        }
                    }.getOrDefault(false)
                    main.post {
                        loading=false;receiver=if(enabled())found else null
                        IosNavBar.setHomeCoverDragging(enabled() && (owned || visible))
                    }
                }
            }
            main.postDelayed(this,150L)
        }
    }
    private fun eligible(v:View):Boolean {
        if(!enabled() || DozeTracker.isDozing || v.display?.displayId!=0 || !v.isAttachedToWindow) return false
        val km=v.context.getSystemService(KeyguardManager::class.java) ?: return false
        if(km.isKeyguardLocked || km.isDeviceLocked) return false
        val am=v.context.getSystemService(ActivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return runCatching {am.getRunningTasks(1).firstOrNull()?.topActivity?.packageName=="com.sec.android.app.launcher"}.getOrDefault(false)
    }
    private fun send(code:Int,delta:Float,velocity:Float=0f,cancel:Boolean=false):Boolean {
        val target=receiver?.takeIf {it.isBinderAlive} ?: return false
        val data=Parcel.obtain()
        val reply=if(code==1) Parcel.obtain() else null
        return try {
            data.writeInterfaceToken(DESCRIPTOR);data.writeLong(id);data.writeFloat(delta)
            if(code==3) {data.writeFloat(velocity);data.writeInt(if(cancel)1 else 0)}
            val ok=target.transact(code,data,reply,if(code==1)0 else IBinder.FLAG_ONEWAY)
            if(!ok) false else if(reply!=null) {reply.readException();reply.readInt()==1} else true
        } catch(t:Throwable) {receiver=null;Log.i(TAG,"Gesture receiver failed: ${t.javaClass.simpleName}");false}
        finally {data.recycle();reply?.recycle()}
    }
    private fun clear() {candidate=false;owned=false;id=-1L;tracker?.recycle();tracker=null}
    fun install():Int {
        val type=HookEnv.findClass("com.android.systemui.statusbar.phone.PhoneStatusBarView") ?: return 0
        val method=type.findMethod("dispatchTouchEvent") {
            it.parameterTypes.contentEquals(arrayOf(MotionEvent::class.java))
        } ?: return 0
        val handle=method.intercept { chain ->
            val v=chain.thisObject as? View ?: return@intercept chain.proceed()
            if(!type.isInstance(v) || Looper.myLooper()!=Looper.getMainLooper()) return@intercept chain.proceed()
            val e=chain.args.firstOrNull() as? MotionEvent ?: return@intercept chain.proceed()
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if(owned) send(3,0f,0f,true)
                    clear()
                    if(receiver?.isBinderAlive==true && v.width>0 && e.x>=0f && e.x<v.width*.67f && eligible(v)) {
                        candidate=true;id=e.downTime;downX=e.rawX;downY=e.rawY
                        tracker=VelocityTracker.obtain().also {it.addMovement(e)}
                    }
                    chain.proceed()
                }
                MotionEvent.ACTION_MOVE -> {
                    if(!candidate && !owned) return@intercept chain.proceed()
                    val dx=e.rawX-downX;val dy=e.rawY-downY
                    tracker?.addMovement(e)
                    if(owned) {
                        if(!enabled() || e.pointerCount!=1) {send(3,dy,0f,true);candidate=false}
                        else { IosNavBar.setHomeCoverDragging(true);send(2,dy) }
                        return@intercept true
                    }
                    if(e.pointerCount!=1 || dy < -8f || abs(dx)>maxOf(24f,abs(dy)*1.5f)) {
                        clear();return@intercept chain.proceed()
                    }
                    // Claim before native panel touch slop, only on a vertical
                    // downward gesture and only when launcher acknowledges.
                    val threshold=maxOf(4f,ViewConfiguration.get(v.context).scaledTouchSlop*.24f)
                    if(dy>threshold && dy>abs(dx)*1.15f) {
                        if(!eligible(v) || !send(1,dy)) {clear();return@intercept chain.proceed()}
                        val cancel=MotionEvent.obtain(e).apply {action=MotionEvent.ACTION_CANCEL}
                        try {chain.proceedWithArgs {it[0]=cancel}} finally {cancel.recycle()}
                        owned=true
                        IosNavBar.setHomeCoverDragging(true)
                        Log.i(TAG,"Native status-bar swipe routed to launcher cover")
                        true
                    } else chain.proceed()
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    if(!owned) {clear();return@intercept chain.proceed()}
                    tracker?.addMovement(e);tracker?.computeCurrentVelocity(1000)
                    send(3,e.rawY-downY,tracker?.yVelocity ?: 0f,e.actionMasked==MotionEvent.ACTION_CANCEL || !enabled())
                    clear()
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if(owned) {send(3,e.rawY-downY,0f,true);true}
                    else {clear();chain.proceed()}
                }
                else -> if(owned) true else chain.proceed()
            }
        }
        ModulePrefs.addListener {main.post {
            main.removeCallbacks(poll)
            if(enabled()) main.post(poll) else {receiver=null;IosNavBar.setHomeCoverDragging(false)}
        }}
        if(enabled()) main.post(poll)
        Log.i(TAG,"Status-bar cover hook installed=${handle!=null}")
        return if(handle!=null)1 else 0
    }
}
