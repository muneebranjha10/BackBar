package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.AbsSeekBar
import android.widget.SeekBar
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.glass.LiquidGlassRenderer
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.util.WeakHashMap
import kotlin.math.ceil

/**
 * Samsung framework.jar confirms AbsSeekBar.drawThumb translates by
 * paddingLeft - thumbOffset and paddingTop for horizontal modes.
 * Never replace onDraw, drawTrack, touch handling, progress or layout.
 * Only replace the native thumb if a complete optical material can be drawn.
 */
internal object QuickPanelJellySliders {
    private val supported = setOf(
        "com.android.systemui.settings.brightness.ToggleSeekBar",
        "com.android.systemui.qs.bar.VolumeToggleSeekBar"
    )
    private val skins = WeakHashMap<SeekBar, Skin>()
    private val main = Handler(Looper.getMainLooper())
    private val reported = HashSet<String>()

    private class Skin {
        val motion = JellySliderSpring()
        val source = RenderNode("LiquidBarNativeTrackSource")
        val renderer by lazy { LiquidGlassRenderer() }
        val matrix = Matrix()
        val path = Path()
        val rect = RectF()
        val corners = FloatArray(4)
        val rim = FloatArray(8)
    }

    private fun active() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.QS_JELLY_SLIDERS,false)

    fun install(): Int = AbsSeekBar::class.java.hookAll("drawThumb") { chain ->
        val view = chain.thisObject as? SeekBar
        val canvas = chain.args.firstOrNull() as? Canvas
        if (view == null || canvas == null || view.javaClass.name !in supported)
            return@hookAll chain.proceed()
        if (!active() || !canvas.isHardwareAccelerated || !view.isShown || !view.isEnabled) {
            if (skins.containsKey(view)) ComposeLiquidGlass.stopCrystalView(view)
            return@hookAll chain.proceed()
        }
        // The entire native track, including its icons, thresholds, warning
        // colors and tick marks, has already been drawn by AbsSeekBar.onDraw.
        if (Guard.run("QuickPanelJellySliders.nativeThumb",false) { render(view,canvas) }) null
        else chain.proceed()
    }

    private fun render(view: SeekBar, canvas: Canvas): Boolean {
        val thumb = view.thumb ?: return false
        val bounds = thumb.bounds
        val mode = view.field("mCurrentMode") as? Int ?: return false
        if (mode == 3 || bounds.isEmpty || view.max<=view.min || view.isIndeterminate ||
            !view.isAttachedToWindow || view.width>4096 || view.height>1024) return false
        val d = view.resources.displayMetrics.density
        if (!d.isFinite() || d<=0f) return false
        // No guessed progress-to-position mapping or artificial travel range.
        // The native drawable already contains the correct LTR/RTL position.
        val cx = bounds.exactCenterX()+view.paddingLeft-view.thumbOffset
        val cy = bounds.exactCenterY()+view.paddingTop
        val skin = skins.getOrPut(view) {
            view.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v:View)=Unit
                override fun onViewDetachedFromWindow(v:View) {
                    ComposeLiquidGlass.stopCrystalView(v)
                    skins.remove(v)?.source?.discardDisplayList()
                    v.removeOnAttachStateChangeListener(this)
                }
            })
            Skin()
        }
        val fraction=((view.progress.toFloat()-view.min)/(view.max.toFloat()-view.min)).coerceIn(0f,1f)
        val animate=ValueAnimator.areAnimatorsEnabled()
        val held=view.isPressed || view.field("isTracking")==true || view.field("mIsDragging")==true
        skin.motion.update(fraction,held,SystemClock.uptimeMillis(),animate)
        val geometry=NativeSliderGeometry.fit(cx,cy,view.width.toFloat(),view.height.toFloat(),
            d,skin.motion.press,skin.motion.stretch) ?: return false
        val w=geometry.width; val h=geometry.height
        val x=cx-w/2f; val y=cy-h/2f; val radius=minOf(w,h)/2f
        skin.rim.fill(radius)
        val live=LiveControlGlass.draw(view,canvas,x,y,w,h,skin.rim,0x0CFFFFFF,PrefKeys.SLIDERS)
        // The exact native progress drawable supplies real local track pixels
        // even when a window capture is unsupported (e.g. scaled mirror).
        // No screenshot or synthetic track is needed for this fallback.
        val local=Guard.run("QuickPanelJellySliders.localLens",false) {
            drawLocal(view,canvas,skin,x,y,w,h,radius,if(live) .30f else 1f)
        }
        if(!live && !local) return false
        skin.rect.set(x,y,x+w,y+h)
        GlassRim.draw(canvas,skin.rect,skin.rim,d,1f,sheen=true,rim=1.6f,reflection=1.45f)
        if(animate && skin.motion.moving)view.postInvalidateOnAnimation()
        val key=view.javaClass.name+if(live) ":live" else ":local"
        if(reported.add(key))Log.i("LiquidBarSlider","$key native geometry glass rendered")
        return true
    }

    private fun drawLocal(view:SeekBar, canvas:Canvas, skin:Skin,
                          x:Float,y:Float,w:Float,h:Float,r:Float,alpha:Float):Boolean {
        val track=view.progressDrawable ?: return false
        if(track.bounds.isEmpty) return false
        val pad=ceil(minOf(w,h)*.40f).toInt().coerceAtLeast(2)
        val rw=ceil(w+pad*2).toInt(); val rh=ceil(h+pad*2).toInt()
        if(rw !in 1..1024 || rh !in 1..1024)return false
        val dark=view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val background=SurfaceBehind.color(view)
        val base=if(Color.alpha(background)>=200)background or 0xFF000000.toInt()
            else if(dark)0xFF25252C.toInt() else 0xFFF0F0F4.toInt()
        skin.source.setPosition(0,0,rw,rh)
        val record=skin.source.beginRecording()
        try {
            record.drawColor(base)
            record.translate(pad-x,pad-y)
            val mirror=view.layoutDirection==View.LAYOUT_DIRECTION_RTL && view.field("mMirrorForRtl")==true
            if(mirror) {
                record.translate((view.width-view.paddingRight).toFloat(),view.paddingTop.toFloat())
                record.scale(-1f,1f)
            } else record.translate(view.paddingLeft.toFloat(),view.paddingTop.toFloat())
            track.draw(record)
        } finally {skin.source.endRecording()}
        skin.matrix.setTranslate(-pad.toFloat(),-pad.toFloat())
        skin.path.rewind()
        skin.path.addRoundRect(0f,0f,w,h,r,r,Path.Direction.CW)
        skin.corners.fill(r)
        val style=GlassConfig.surface(PrefKeys.SLIDERS).style
        val saved=canvas.save()
        return try{
            canvas.translate(x,y)
            skin.renderer.drawSource(canvas,skin.path,skin.source,skin.matrix,w,h,skin.corners,
                0x12FFFFFF,style.copy(crystal=true,overlay=false,
                    refraction=maxOf(style.refraction,1.35f),reflection=maxOf(style.reflection,1.3f),
                    rim=maxOf(style.rim,1.25f)),alpha)
        }finally{canvas.restoreToCount(saved)}
    }

    fun refresh() { main.post {
        skins.keys.toList().forEach {
            ComposeLiquidGlass.stopCrystalView(it)
            it.invalidate()
        }
    } }
}
