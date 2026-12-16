package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.launcher.CoverSheetMotion
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * The real SystemUI shade on unlocked apps. Draw a moving wallpaper/glass
 * surface BEFORE dispatchDraw of the actual panel children, and clip to
 * the moving rounded contour. Native notifications, status header, actions,
 * touch routing and the single native navigation handle are never replaced.
 */
internal object AppShadeCover {
    private const val TAG="LiquidBarAppShade"
    private const val PANEL="com.android.systemui.shade.NotificationPanelViewController"
    private const val PANEL_VIEW="com.android.systemui.shade.NotificationPanelView"
    private const val HOME="com.sec.android.app.launcher"
    private val main=Handler(Looper.getMainLooper())
    private val controllers=WeakHashMap<View,WeakReference<Any>>()
    private val materials=WeakHashMap<View,Material>()
    private var session:WeakReference<View>?=null
    private var originUntil=0L
    private var excludedUntil=0L
    private var lastLog=""
    private var visibleFrame:BackdropFrame?=null
    private var lastForegroundCheck=-10000L
    private var foregroundPackage:String?=null
    private fun enabled()=GlassConfig.enabled && GlassConfig.homeCoverGlass
    // Only expose the wallpaper texture when the app shade is displaying
    // the matching opaque wallpaper. No app-window capture.
    fun visibleWallpaperFrame(v:View):BackdropFrame? =
        visibleFrame?.takeIf { enabled() && session?.get()?.rootView === v.rootView && !it.bitmap.isRecycled }

    private fun setVisibleFrame(frame: BackdropFrame?) {
        val previous = visibleFrame
        visibleFrame = frame
        // The panel can redraw without re-recording its children's display lists.
        if (notificationMode() && (previous?.bitmap !== frame?.bitmap || previous?.screenRect != frame?.screenRect)) {
            IosNotificationCards.refresh()
        }
    }
    private fun notificationMode()=GlassConfig.iosNotificationCenter
    private fun unlocked(v:View):Boolean {
        val km=v.context.getSystemService(KeyguardManager::class.java) ?: return false
        return !km.isKeyguardLocked && !km.isDeviceLocked && !DozeTracker.isDozing
    }
    private fun foreground(v:View,force:Boolean=false):String? {
        val now=SystemClock.uptimeMillis()
        if(force || now-lastForegroundCheck>=350L) {
            lastForegroundCheck=now
            val am=v.context.getSystemService(ActivityManager::class.java)
            @Suppress("DEPRECATION")
            foregroundPackage=runCatching {am?.getRunningTasks(1)?.firstOrNull()?.topActivity?.packageName}.getOrNull()
        }
        return foregroundPackage
    }
    fun noteDown(v:View,x:Float) {
        if(session?.get()!=null)return
        val now=SystemClock.uptimeMillis()
        if(!enabled() || !unlocked(v) || v.width<=0 || v.display?.displayId!=0) {
            originUntil=0L;return
        }
        if(x<0f || x>=v.width*.67f) {originUntil=0L;excludedUntil=now+3000L;return}
        excludedUntil=0L
        // Home readiness is checked independently on a worker. Do not make
        // a duplicate foreground query here when all cards are styled.
        originUntil=if(notificationMode() || foreground(v,true)!=HOME) now+3000L else 0L
    }
    fun homeClaimed() {
        originUntil = 0L
        if (session?.get() != null) reset()
        // Ignore the cancelled shade's final frames. A new DOWN resets this.
        excludedUntil = SystemClock.uptimeMillis() + 350L
    }
    private fun remember(p:Any) {
        if(Looper.myLooper()!=Looper.getMainLooper())return
        val v=p.field("mView") as? View ?: return
        controllers[v]=WeakReference(p)
        if(enabled() && v.isAttachedToWindow) v.postInvalidateOnAnimation()
    }
    fun install():Int {
        val type=HookEnv.findClass(PANEL)
        var hooks=0
        for(name in listOf("onFinishInflate","setExpandedHeightInternal","setExpandedFraction",
            "updateExpandedHeight\$1","setExpandedHeight","handleExternalTouch","notifyExpandingStarted")) {
            hooks+=type.hookAllAfter(name) {chain,_ -> chain.thisObject?.let(::remember)}
        }
        hooks+=type.hookAllAfter("onBarStateChanged") {chain,_ ->
            if((chain.args.firstOrNull() as? Number)?.toInt()!=0)reset()
        }
        hooks+=type.hookAllAfter("setBouncerShowing") {chain,_ ->
            if(chain.thisObject.field("mBouncerShowing")==true)reset()
        }
        val panelType=HookEnv.findClass(PANEL_VIEW)
        val draw=panelType?.findMethod("dispatchDraw") {
            it.declaringClass==panelType && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        }
        if(draw?.intercept { chain ->
            val v=chain.thisObject as? View ?: return@intercept chain.proceed()
            val canvas=chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if(!enabled() || Looper.myLooper()!=Looper.getMainLooper())return@intercept chain.proceed()
            val pose=Guard.run("$TAG.prepare",null as Pose?) {prepare(v)}
            if (pose == null) {
                if (session?.get() === v) setVisibleFrame(null)
                return@intercept chain.proceed()
            }
            val frame = Guard.run("$TAG.material", null as BackdropFrame?) {
                val material = materials.getOrPut(v) { Material() }
                val save = canvas.save()
                try {
                    val drawn = material.begin(canvas, v, pose)
                    Guard.run("$TAG.rim", Unit) { material.finish(canvas, v, pose) }
                    drawn
                } finally {
                    canvas.restoreToCount(save)
                }
            }
            setVisibleFrame(frame)
            // The native draw always runs with its own canvas state.
            chain.proceed()
        }!=null)hooks++
        DozeTracker.addListener {if(DozeTracker.isDozing)main.post {reset()}}
        HookEnv.log("$TAG: native panel lifecycle/draw hooks=$hooks")
        return hooks
    }
    private fun report(s:String) {
        if(lastLog!=s) {lastLog=s;HookEnv.log("$TAG: $s")}
    }
    private data class Pose(val fraction:Float,val width:Int,val height:Int,val bottom:Float,
        val shift:Float,val radius:Float,val density:Float)
    private fun prepare(v:View):Pose? {
        if(!v.isAttachedToWindow || !v.isShown || v.display?.displayId!=0 ||
            v.resources.configuration.orientation!=Configuration.ORIENTATION_PORTRAIT ||
            !unlocked(v)) {if(session?.get()===v)reset();return null}
        val p=controllers[v]?.get() ?: v.field("mTouchHandler").field("this\$0")
            ?: run {report("controller not associated yet");return null}
        if(p.field("mView")!==v)return null
        controllers[v]=WeakReference(p)
        val state=p.field("mBarState") as? Number
        if((state!=null && state.toInt()!=0) || p.field("mBouncerShowing")==true ||
            p.field("mDozing")==true || p.field("mExpandingFromHeadsUp")==true) {reset();return null}
        val qs=p.field("mQsController")
        val fullQs=qs.field("mExpanded")==true || qs.field("mQsExpanded")==true ||
            p.field("mQsExpandedOnTouchDown")==true
        if(fullQs) {reset();return null}
        val root=v.rootView
        val w=v.width;val h=v.height
        if(w<=0 || h<=0 || root.height<=0)return null
        val native=(p.field("mExpandedFraction") as? Number)?.toFloat()?.takeIf {it.isFinite()}
        val height=(p.field("mExpandedHeight") as? Number)?.toFloat()?.takeIf {it.isFinite()}
        val maximum=if(native==null) (p.call("getMaxPanelHeight") as? Number)?.toFloat()?.takeIf {it.isFinite() && it>0f} else null
        val f=(native ?: if(height!=null) height/(maximum ?: h.toFloat()) else 0f).coerceIn(0f,1f)
        if(f<=.001f) {if(session?.get()===v)reset();return null}
        val now=SystemClock.uptimeMillis()
        val pkg=foreground(v)
        val origin=session?.get()===v || (now>=excludedUntil &&
            (now<originUntil || (pkg!=null && pkg!=SystemUiModule.PACKAGE && (pkg!=HOME || notificationMode()))))
        if(!origin)return null
        if(session?.get()!==v) {
            session=WeakReference(v)
            report("real notification panel drawing; app-origin or notification mode")
        }
        val bottom=AppShadeMotion.bottom(f,h.toFloat())
        val d=v.resources.displayMetrics.density
        val radius=AppShadeMotion.radius(w.toFloat(),h.toFloat(),d)
        return Pose(f,w,h,bottom,bottom-h,radius,d)
    }
    private fun reset() {
        val v=session?.get()
        session=null;setVisibleFrame(null)
        materials.clear()
        v?.postInvalidateOnAnimation()
        if(SystemClock.uptimeMillis()>=originUntil)originUntil=0L
    }
    fun refresh() {
        main.post {
            Guard.run("$TAG.refresh", Unit) {
                if (!enabled()) {
                    originUntil = 0L
                    excludedUntil = 0L
                    reset()
                } else {
                    controllers.keys.toList().forEach { if (it.isAttachedToWindow) it.invalidate() }
                }
            }
        }
    }
    private class Material {
        private val shape=Path()
        private val translated=Path()
        private val dest=RectF()
        private val fill=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val edge=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE}
        private val radii=FloatArray(4)
        private var bitmap:Bitmap?=null
        private var frame:BackdropFrame?=null
        private var lens:BackdropV2Lens?=null
        private var gradient:LinearGradient?=null
        private var lastW=0
        private var lastH=0
        private var lastRadius=-1f
        private fun geometry(p:Pose) {
            if(lastW!=p.width || lastH!=p.height || lastRadius!=p.radius) {
                lastW=p.width;lastH=p.height;lastRadius=p.radius
                shape.rewind()
                shape.addRoundRect(0f,0f,p.width.toFloat(),p.height.toFloat(),p.radius,p.radius,Path.Direction.CW)
                radii.fill(p.radius)
                gradient=LinearGradient(0f,0f,p.width.toFloat(),p.height.toFloat(),
                    intArrayOf(0x45FFFFFF,0x0AFFFFFF,0x38FFFFFF),
                    floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
                frame=null
            }
            translated.rewind();translated.addPath(shape,0f,p.shift)
        }
        fun begin(c:Canvas,v:View,p:Pose): BackdropFrame? {
            geometry(p)
            // A rounded aperture reveals the OEM's actual children as they
            // enter. No translation or visibility modification of a real row.
            c.clipPath(translated)
            val source=HomeLockWallpaper.preview()
            val alpha=CoverSheetMotion.wallpaperAt(p.fraction)
            if(source!=null && !source.isRecycled) {
                if(bitmap!==source || frame==null) {
                    bitmap=source
                    val s=maxOf(p.width.toFloat()/source.width,p.height.toFloat()/source.height)
                    val w=(source.width*s).roundToInt();val h=(source.height*s).roundToInt()
                    val x=(p.width-w)/2;val y=(p.height-h)/2
                    frame=BackdropFrame(source,Rect(x,y,x+w,y+h),source.width.toFloat()/w)
                }
                if(alpha>0f) {
                    val rect=frame?.screenRect ?: return null
                    dest.set(rect.left.toFloat(),rect.top+p.shift,rect.right.toFloat(),rect.bottom+p.shift)
                    fill.shader=null;fill.style=Paint.Style.FILL;fill.color=Color.WHITE
                    fill.alpha=(alpha*255f).toInt()
                    c.drawBitmap(source,null,dest,fill)
                    // A light legibility scrim, behind the actual notification
                    // text, rather than tinting or obscuring native content.
                    fill.color=Color.argb((alpha*32f).toInt(),0,0,0)
                    c.drawRect(0f,0f,p.width.toFloat(),p.bottom,fill)
                    // Only a fully settled, successfully drawn wallpaper can
                    // be sampled by a card that might be cached across frames.
                    if (p.shift == 0f && alpha == 1f && notificationMode()) {
                        val xy = IntArray(2)
                        v.getLocationOnScreen(xy)
                        val mapped = Rect(rect).apply { offset(xy[0], xy[1]) }
                        return BackdropFrame(source, mapped, source.width.toFloat() / mapped.width())
                    }
                }
            } else {
                bitmap=null;frame=null
                // The native shade blur stays in charge when the selected
                // wallpaper cannot be retrieved. No synthetic replacement.
                fill.shader=null;fill.style=Paint.Style.FILL
                fill.color=Color.argb((18f*alpha).toInt(),255,255,255)
                c.drawRect(0f,0f,p.width.toFloat(),p.bottom,fill)
            }
            return null
        }
        fun finish(c:Canvas,v:View,p:Pose) {
            val a=AppShadeMotion.rimAlpha(p.fraction)
            if(a<=0f)return
            val save=c.save()
            try {
                c.translate(0f,p.shift)
                val texture=frame
                val drawn=texture!=null && CoverSheetMotion.wallpaperAt(p.fraction)>.35f &&
                    Guard.run("$TAG.optics",false) {
                        val shader=lens ?: BackdropV2Lens().also {lens=it}
                        // Wallpaper-only refraction, never captured app content.
                        shader.draw(c,shape,texture,0f,0f,p.width.toFloat(),p.height.toFloat(),radii,
                            12f*p.density,5f*p.density,continuousEdge=true,
                            fast=(v.display?.refreshRate ?: 60f)>90f,
                            opacity=a*.40f,dispersionOverride=.16f,clearCover=true)
                    }
                if(!drawn) {
                    edge.shader=gradient;edge.strokeWidth=.75f*p.density
                    edge.alpha=(190f*a).toInt()
                    c.drawPath(shape,edge)
                }
            } finally {c.restoreToCount(save)}
        }
    }
}
