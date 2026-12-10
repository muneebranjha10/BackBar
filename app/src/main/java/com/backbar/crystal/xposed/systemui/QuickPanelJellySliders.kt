package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RenderNode
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.AbsSeekBar
import android.widget.SeekBar
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.util.WeakHashMap

/** Only the two native Samsung SeekBar subclasses verified in supplied SystemUI. */
internal object QuickPanelJellySliders {
    private val supported = setOf(
        "com.android.systemui.settings.brightness.ToggleSeekBar",
        "com.android.systemui.qs.bar.VolumeToggleSeekBar"
    )
    private val skins = WeakHashMap<SeekBar, Skin>()
    private val main = Handler(Looper.getMainLooper())
    private class Skin {
        val motion = JellySliderSpring()
        val thumb = KyantThumb()
        val node = RenderNode("LiquidBarJellySlider")
    }
    private fun active() = GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.QS_JELLY_SLIDERS,false)
    fun install(): Int = AbsSeekBar::class.java.hookAll("onDraw") { chain ->
        val view = chain.thisObject as? SeekBar
        val canvas = chain.args.firstOrNull() as? Canvas
        if (view == null || canvas == null || view.javaClass.name !in supported ||
            !active() || !canvas.isHardwareAccelerated || !view.isShown) return@hookAll chain.proceed()
        if (Guard.run("QuickPanelJellySliders.draw",false) { render(view,canvas) }) null else chain.proceed()
    }
    private fun render(view: SeekBar, canvas: Canvas): Boolean {
        val d=view.resources.displayMetrics.density
        val w=view.width.toFloat(); val h=view.height.toFloat()
        val left=view.paddingLeft.toFloat(); val right=w-view.paddingRight
        val top=view.paddingTop.toFloat(); val bottom=h-view.paddingBottom
        if (!d.isFinite() || d<=0f || w>4096f || h>1024f ||
            right-left < 80f*d || bottom-top < 24f*d || view.tickMark!=null ||
            view.isIndeterminate || view.max<=view.min) return false
        val fraction=((view.progress.toFloat()-view.min)/(view.max.toFloat()-view.min)).coerceIn(0f,1f)
        val skin=skins.getOrPut(view){ Skin() }
        val animate=view.isEnabled && ValueAnimator.areAnimatorsEnabled()
        val now=SystemClock.uptimeMillis()
        skin.motion.update(fraction,(view.isPressed || view.field("isTracking")==true) && view.isEnabled,now,animate)
        val dark=view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val base=if(dark) 0xFF25252C.toInt() else 0xFFF0F0F4.toInt()
        val activeColor=ThumbContrast.againstThumb(view.progressTintList?.getColorForState(view.drawableState,Color.WHITE) ?: 0xFFB5C8E8.toInt())
        val inactive=view.progressBackgroundTintList?.getColorForState(view.drawableState,0x60787880) ?: 0x60787880
        skin.node.setPosition(0,0,view.width,view.height)
        val recording=skin.node.beginRecording()
        try {
            skin.thumb.drawSlider(recording,left,right,(top+bottom)/2f,fraction,
                view.layoutDirection==android.view.View.LAYOUT_DIRECTION_RTL,
                skin.motion.press.coerceIn(0f,1f),skin.motion.velocity,d,activeColor,inactive,base,
                if(view.isEnabled)1f else .38f,boundsTop=top,boundsBottom=bottom)
        } finally { skin.node.endRecording() }
        canvas.drawRenderNode(skin.node)
        // Sample the real excluded-window backdrop through the moving thumb.
        // The existing local optical thumb remains as fallback.
        val reach=20f*d*1.3f*1.1f
        val centerX=left+reach+(right-left-2f*reach)*
            (if(view.layoutDirection==android.view.View.LAYOUT_DIRECTION_RTL)1f-fraction else fraction)
        val centerY=(top+bottom)/2f
        val stretch=(kotlin.math.abs(skin.motion.velocity)*.6f).coerceAtMost(.1f)
        val scale=1f+.3f*skin.motion.press.coerceIn(0f,1f)
        val tw=(40f*d*scale*(1f+stretch)).coerceAtMost(2f*minOf(centerX-left,right-centerX))
        val th=(24f*d*scale*(1f-stretch/2f)).coerceAtMost(bottom-top)
        if(tw>0f && th>0f && view.isEnabled) {
            LiveControlGlass.draw(view,canvas,centerX-tw/2f,centerY-th/2f,tw,th,
                FloatArray(8){th/2f},0x20FFFFFF,PrefKeys.SLIDERS)
        }
        if(animate && skin.motion.moving) view.postInvalidateOnAnimation()
        return true
    }
    fun refresh() { main.post {
        skins.keys.toList().forEach {
            com.backbar.crystal.xposed.glass.ComposeLiquidGlass.stopCrystalView(it)
            it.invalidate()
        }
    } }
}
