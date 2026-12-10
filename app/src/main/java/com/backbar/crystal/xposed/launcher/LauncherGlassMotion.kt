package com.backbar.crystal.xposed.launcher

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.glass.LiquidGlassRenderer
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Verified One UI Home DEX: RecentScreen and its Transition override,
 * PageIndicatorView.currentActiveMarker and g4.g.l WallpaperImageView.
 * Only OEM blur factor and indicator material are changed.
 */
internal object LauncherGlassMotion {
    private const val INDICATOR="com.honeyspace.ui.common.pageindicator.PageIndicatorView"
    private const val WALLPAPER="com.honeyspace.core.background.WallpaperImageView"
    private var wallpaper=WeakReference<View>(null)
    private val skins=WeakHashMap<ViewGroup,Skin>()
    private val main=Handler(Looper.getMainLooper())
    private val blurHook=ThreadLocal<Boolean>()
    private var indicatorReported=false
    private fun active(key:String)=ModulePrefs.boolean(PrefKeys.ENABLED,false) && ModulePrefs.boolean(key,false)
    fun install() {
        var count=0
        for(name in listOf("com.honeyspace.sdk.RecentScreen","com.honeyspace.sdk.RecentScreen\$Transition")) {
            count+=HookEnv.findClass(name).hookAll("getBlurFactor") { chain ->
                if(blurHook.get()==true) return@hookAll chain.proceed()
                blurHook.set(true)
                try {
                    val result=chain.proceed()
                    val value=result as? Float
                    if(active(PrefKeys.RECENTS_BLUR) && value!=null && value.isFinite() && value in 0f..1f)
                        (value*1.28f).coerceAtMost(1f) else result
                }finally{blurHook.remove()}
            }
        }
        val manager=HookEnv.findClass("g4.g")
        for(method in listOf("addWallpaperView","addViews")) {
            count+=manager.hookAllAfter(method) { chain,_ ->
                val v=chain.thisObject.field("l") as? View
                if(v?.javaClass?.name==WALLPAPER)wallpaper=WeakReference(v)
            }
        }
        count+=ViewGroup::class.java.hookAll("dispatchDraw") { chain ->
            val v=chain.thisObject as? ViewGroup
            val c=chain.args.firstOrNull() as? Canvas
            val result=chain.proceed()
            if(v!=null && c!=null && v.javaClass.name==INDICATOR && active(PrefKeys.LAUNCHER_INDICATOR)) {
                Guard.run("LauncherGlassMotion.indicator",Unit) { draw(v,c) }
            }
            result
        }
        ModulePrefs.addListener {
            main.post { skins.keys.toList().forEach{it.invalidate()} }
        }
        HookEnv.log("LauncherGlassMotion: $count matched hooks")
    }
    private class Skin {
        var x=Float.NaN
        var velocity=0f
        var last=0L
        val node=RenderNode("LiquidBarIndicatorWallpaper")
        val renderer=LiquidGlassRenderer()
        val path=Path()
        val rect=RectF()
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        val matrix=Matrix()
        val markerRect=Rect()
        val viewLocation=IntArray(2)
        val sourceLocation=IntArray(2)
    }
    private fun draw(v:ViewGroup,c:Canvas) {
        if(!c.isHardwareAccelerated || !v.isShown || v.width<=0 || v.height<=0)return
        val marker=v.field("currentActiveMarker") as? View ?: return
        if(!marker.isShown || marker.width<=0 || marker.height<=0 || marker.field("isFinder")==true)return
        val d=v.resources.displayMetrics.density
        if(!d.isFinite() || d<=0f)return
        val skin=skins.getOrPut(v){Skin()}
        marker.getDrawingRect(skin.markerRect)
        v.offsetDescendantRectToMyCoords(marker,skin.markerRect)
        val goal=skin.markerRect.exactCenterX()
        val cy=skin.markerRect.exactCenterY()
        val now=SystemClock.uptimeMillis()
        val elapsed=now-skin.last
        if(!skin.x.isFinite() || elapsed>200L || elapsed<0L || !ValueAnimator.areAnimatorsEnabled()){
            skin.x=goal;skin.velocity=0f
        }else{
            val dt=elapsed.coerceIn(1L,32L).toFloat()/1000f
            repeat(4){
                skin.velocity+=((goal-skin.x)*280f-skin.velocity*24f)*dt/4f
                skin.x+=skin.velocity*dt/4f
            }
            if(abs(goal-skin.x)<.3f && abs(skin.velocity)<3f){skin.x=goal;skin.velocity=0f}
        }
        skin.last=now
        val width=minOf(skin.markerRect.width().toFloat(), (20f+abs(skin.velocity)/120f).coerceAtMost(30f)*d)
        val height=minOf(skin.markerRect.height().toFloat(),14f*d)
        if(width<6f*d || height<5f*d || width>v.width || height>v.height)return
        val x=(skin.x-width/2f).coerceIn(0f,v.width-width)
        val y=(cy-height/2f).coerceIn(0f,v.height-height)
        skin.rect.set(x,y,x+width,y+height)
        val r=height/2f
        val saved=c.save()
        try{
            val source=wallpaper.get()?.call("getBlurImageView") as? ImageView
            val live=if(source!=null) Guard.run("LauncherGlassMotion.wallpaper",false){
                renderWallpaper(v,c,skin,source,x,y,width,height,r)
            }else false
            if(!live){
                skin.paint.color=if((v.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES)
                    0x407E9DBB else 0x402F4058
                // The native dots and Finder graphics remain untouched.
                c.drawRoundRect(skin.rect,r,r,skin.paint)
                GlassRim.draw(c,skin.rect,FloatArray(8){r},d,1f,rim=2f,reflection=1.5f)
            }
        }finally{c.restoreToCount(saved)}
        if(skin.velocity!=0f || skin.x!=goal)v.postInvalidateOnAnimation()
        if(!indicatorReported){indicatorReported=true;HookEnv.log("LauncherGlassMotion: active indicator rendered") }
        // Native children, markers, accessibility and click targets draw next.
    }
    private fun renderWallpaper(v:ViewGroup,c:Canvas,skin:Skin,source:ImageView,
                                x:Float,y:Float,w:Float,h:Float,r:Float):Boolean {
        // Only the dedicated OEM wallpaper image is recorded, never the
        // launcher window, app icons, task previews, or protected pixels.
        if(!source.isAttachedToWindow || !source.isShown || source.drawable==null ||
            source.rootView!==v.rootView || !source.matrix.isIdentity || !v.matrix.isIdentity)return false
        v.getLocationOnScreen(skin.viewLocation);source.getLocationOnScreen(skin.sourceLocation)
        val sx=skin.viewLocation[0]+x-skin.sourceLocation[0]
        val sy=skin.viewLocation[1]+y-skin.sourceLocation[1]
        val pad=12
        if(sx-pad<0 || sy-pad<0 || sx+w+pad>source.width || sy+h+pad>source.height)return false
        val rw=kotlin.math.ceil(w+pad*2).toInt();val rh=kotlin.math.ceil(h+pad*2).toInt()
        skin.node.setPosition(0,0,rw,rh)
        val recording=skin.node.beginRecording()
        try {
            recording.translate(pad-sx,pad-sy)
            source.draw(recording)
        } finally {skin.node.endRecording()}
        skin.path.rewind()
        skin.path.addRoundRect(0f,0f,w,h,r,r,Path.Direction.CW)
        skin.matrix.setTranslate(-pad.toFloat(),-pad.toFloat())
        val save=c.save()
        return try{
            c.translate(x,y)
            skin.renderer.drawSource(c,skin.path,skin.node,skin.matrix,w,h,FloatArray(4){r},
                0x15FFFFFF,LiquidGlassStyle(crystal=true,refraction=1.1f,reflection=1.3f,rim=1.25f))
        }finally{c.restoreToCount(save)}
    }
}
