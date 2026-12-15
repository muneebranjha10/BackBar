package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference

/**
 * In-app counterpart to LauncherCoverSheet. Uses the REAL native shade,
 * not an unlocked imitation of keyguard placed on top of another app.
 * Samsung owns the backdrop, notifications, touches, and navigation.
 * The only extra surface is a non-touchable drawable in the shade's overlay.
 * No app pixels, secure surfaces, wallpaper substitute, or screenshot.
 */
internal object AppShadeCover {
    private const val TAG="LiquidBarAppShade"
    private const val PANEL="com.android.systemui.shade.NotificationPanelViewController"
    private const val PANEL_VIEW="com.android.systemui.shade.NotificationPanelView"
    private const val ROOT="com.android.systemui.shade.NotificationShadeWindowView"
    private const val HOME="com.sec.android.app.launcher"
    private val main=Handler(Looper.getMainLooper())
    private var originUntil=0L
    private var excludedUntil=0L
    private var active=false
    private var queued=false
    private var controller:WeakReference<Any>?=null
    private var candidate:WeakReference<Any>?=null
    private var rootRef:WeakReference<View>?=null
    private var drawable:Rim?=null
    private var lastLog=""
    private fun enabled()=GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)
    private fun unlocked(v:View):Boolean {
        val km=v.context.getSystemService(KeyguardManager::class.java) ?: return false
        return !km.isKeyguardLocked && !km.isDeviceLocked && !DozeTracker.isDozing
    }
    private fun foregroundApp(v:View):Boolean {
        val am=v.context.getSystemService(ActivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val pkg=runCatching {am.getRunningTasks(1).firstOrNull()?.topActivity?.packageName}.getOrNull()
        return pkg!=null && pkg!=HOME && pkg!=SystemUiModule.PACKAGE
    }
    /** Called only for a genuine new status-bar touch; no gesture is consumed. */
    fun noteDown(v:View,x:Float) {
        if(active)return // native shade owns the closing gesture
        val now=SystemClock.uptimeMillis()
        if(!enabled() || !unlocked(v) || v.width<=0 || v.display?.displayId!=0) {
            originUntil=0L
            return
        }
        if(x<0f || x>=v.width*.67f) {
            originUntil=0L;excludedUntil=now+2500L
        } else {
            excludedUntil=0L
            originUntil=if(foregroundApp(v)) now+2500L else 0L
        }
    }
    fun install():Int {
        val type=HookEnv.findClass(PANEL)
        var hooks=0
        for(name in listOf("setExpandedHeightInternal","setExpandedFraction","updateExpandedHeight\$1","setExpandedHeight")) {
            hooks+=type.hookAllAfter(name) {chain,_ -> chain.thisObject?.let(::enqueue)}
        }
        hooks+=HookEnv.findClass(PANEL+"\$TouchHandler").hookAllAfter("handleTouch\$1") {chain,_ ->
            chain.thisObject.field("this\$0")?.let(::enqueue)
        }
        // Some Samsung builds drive the panel from external-touch callbacks.
        hooks+=HookEnv.findClass(PANEL_VIEW).hookAllAfter("dispatchDraw") {chain,_ ->
            if(!enabled())return@hookAllAfter
            val v=chain.thisObject as? View ?: return@hookAllAfter
            val p=v.field("mTouchHandler").field("this\$0") ?: return@hookAllAfter
            val f=(p.field("mExpandedFraction") as? Number)?.toFloat() ?: return@hookAllAfter
            if(active || f>.001f)enqueue(p)
        }
        hooks+=type.hookAllAfter("onBarStateChanged") {chain,_ ->
            if(chain.args.firstOrNull()!=0) reset()
        }
        hooks+=type.hookAllAfter("setBouncerShowing") {chain,_ ->
            if(chain.thisObject.field("mBouncerShowing")==true)reset()
        }
        DozeTracker.addListener { if(DozeTracker.isDozing)main.post {reset()} }
        HookEnv.log("$TAG installed hooks=$hooks")
        return hooks
    }
    private fun enqueue(p:Any) {
        if(Looper.myLooper()!=Looper.getMainLooper())return
        if(!enabled()) {if(active)reset();return}
        candidate=WeakReference(p)
        if(queued)return
        queued=true
        Choreographer.getInstance().postFrameCallback {
            queued=false
            candidate?.get()?.let {Guard.run("$TAG.update",Unit) {update(it)}}
        }
    }
    private fun report(s:String) {
        if(s!=lastLog) {lastLog=s;HookEnv.log("$TAG: $s")}
    }
    private fun update(p:Any) {
        val f=(p.field("mExpandedFraction") as? Number)?.toFloat()?.takeIf {it.isFinite()}
            ?.coerceIn(0f,1f) ?: run {reset();return}
        val v=p.field("mView") as? View ?: run {reset();return}
        if(f<=.001f) {reset();return}
        val state=p.field("mBarState") as? Number
        val locked= !unlocked(v) || (state!=null && state.toInt()!=0) ||
            p.field("mBouncerShowing")==true || p.field("mDozing")==true
        val qs=p.field("mQsExpanded")==true || p.field("mExpandingFromHeadsUp")==true ||
            p.field("mQsController").field("mQsExpanded")==true
        val now=SystemClock.uptimeMillis()
        // Accept a real app-originated shade expansion, including a native
        // pull-down route where PhoneStatusBarView did not receive the DOWN.
        val appOrigin=active || (now>=excludedUntil &&
            (now<originUntil || foregroundApp(v)))
        if(!AppShadeMotion.eligible(enabled(),!locked,DozeTracker.isDozing,
                v.height>v.width,v.display?.displayId==0,appOrigin,qs)) {
            if(active)reset()
            return
        }
        if(!active) {
            val root=generateSequence(v){it.parent as? View}.firstOrNull {it.javaClass.name==ROOT}
                ?: v.rootView.takeIf {it.javaClass.name==ROOT}
                ?: run {report("native shade root unavailable");return}
            if(!root.isAttachedToWindow || root.width<=0 || root.height<=0)return
            controller=WeakReference(p)
            rootRef=WeakReference(root)
            drawable=Rim(root).also {root.overlay.add(it)}
            root.addOnAttachStateChangeListener(detach)
            active=true
            report("app-origin native shade transition active")
        }
        val root=rootRef?.get()
        if(root==null || !root.isAttachedToWindow || controller?.get()!==p) {reset();return}
        drawable?.move(f)
    }
    private val detach=object:View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v:View)=Unit
        override fun onViewDetachedFromWindow(v:View) {if(rootRef?.get()===v)reset()}
    }
    private fun reset() {
        if(Looper.myLooper()!=Looper.getMainLooper()) {main.post {reset()};return}
        val root=rootRef?.get()
        drawable?.let {root?.overlay?.remove(it)}
        root?.removeOnAttachStateChangeListener(detach)
        drawable=null;rootRef=null;controller=null;active=false
        // Keep a pending gesture armed until native expansion starts.
        if(SystemClock.uptimeMillis()>=originUntil)originUntil=0L
    }
    fun refresh() {main.post {if(!enabled()) {originUntil=0L;excludedUntil=0L;reset()}}}
    private class Rim(v:View):Drawable() {
        private val owner=WeakReference(v)
        private val path=Path()
        private val rect=RectF()
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
        private var fraction=0f
        private var lastW=0
        private var lastH=0
        private var shader:LinearGradient?=null
        fun move(f:Float) {
            val v=owner.get() ?: return
            if(bounds.width()!=v.width || bounds.height()!=v.height)setBounds(0,0,v.width,v.height)
            if(fraction!=f) {fraction=f;invalidateSelf();v.postInvalidateOnAnimation()}
        }
        override fun draw(canvas:Canvas) {
            val v=owner.get() ?: return
            val w=v.width;val h=v.height
            val opacity=AppShadeMotion.rimAlpha(fraction)
            if(w<=0 || h<=0 || opacity<=0f)return
            val d=v.resources.displayMetrics.density
            val bottom=AppShadeMotion.bottom(fraction,h.toFloat())
            val radius=AppShadeMotion.radius(w.toFloat(),bottom,d)
            if(radius<=0f)return
            // A fixed-size sheet translated by the native expansion. Only
            // its lower contour is painted; no opaque cover over app content.
            val shift=bottom-h
            rect.set(.6f*d,shift+.6f*d,w-.6f*d,bottom-.6f*d)
            if(rect.height()<=0f || rect.width()<=0f)return
            path.rewind()
            path.addRoundRect(rect,radius,radius,Path.Direction.CW)
            if(lastW!=w || lastH!=h) {
                lastW=w;lastH=h
                shader=LinearGradient(0f,0f,w.toFloat(),0f,
                    intArrayOf(0x10FFFFFF,0x60FFFFFF,0x28FFFFFF,0x58FFFFFF,0x10FFFFFF),
                    floatArrayOf(0f,.18f,.5f,.82f,1f),Shader.TileMode.CLAMP)
            }
            paint.shader=shader
            paint.strokeWidth=.85f*d
            paint.alpha=(255f*opacity).toInt()
            val save=canvas.save()
            try {
                canvas.clipRect(0f,maxOf(0f,bottom-radius-12f*d),w.toFloat(),bottom)
                canvas.drawPath(path,paint)
            } finally {canvas.restoreToCount(save)}
        }
        override fun setAlpha(alpha:Int)=Unit
        override fun setColorFilter(colorFilter:ColorFilter?)=Unit
        override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
}
