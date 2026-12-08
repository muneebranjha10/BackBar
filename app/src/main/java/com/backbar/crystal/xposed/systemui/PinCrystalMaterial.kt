package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.xposed.glass.LiquidGlassShader
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import com.backbar.crystal.xposed.glass.PressHighlight
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Port of the supplied GlassLayer ViewGlassDrawable shape resolution,
 * LiquidGlassShader original (non-crystal) optical path, LiquidButton scale
 * and InteractiveHighlight / DampedDragAnimation spring constants.
 * No synthetic circle, duplicate rim, radial flash or opaque painted layer.
 * Only sample the ordinary wallpaper asset. If unavailable, keep stock.
 */
internal class PinCrystalMaterial {
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val outline = Outline()
    private val outlineRect = Rect()
    private val bounds = RectF()
    private val matrix = Matrix()
    private val loc = IntArray(2)
    private val rootLoc = IntArray(2)
    private val radii = FloatArray(4)
    private val shapeRadii = FloatArray(8)
    private var shader: RuntimeShader? = null
    private var image: Bitmap? = null
    private var imageShader: BitmapShader? = null
    private var last = 0L
    private var session = -1L
    // Original InteractiveHighlight pressSpec: spring(0.5f, 300f, .001f).
    private val highlight = Spring(.5f,300f)
    // Original DampedDragAnimation scaleXSpec / scaleYSpec.
    private val scaleX = Spring(.6f,250f)
    private val scaleY = Spring(.7f,250f)

    private class Spring(dampingRatio:Float, private val stiffness:Float) {
        private val damping=2f*dampingRatio*sqrt(stiffness)
        var value=0f
        var velocity=0f
        fun reset() { value=0f; velocity=0f }
        fun advance(target:Float, dt:Float):Boolean {
            val steps=ceil(dt*240f).toInt().coerceAtLeast(1)
            val h=dt/steps
            repeat(steps) {
                velocity+=(stiffness*(target-value)-damping*velocity)*h
                value+=velocity*h
            }
            if(abs(value-target)<.001f && abs(velocity)<.02f) {
                value=target; velocity=0f; return false
            }
            return true
        }
    }

    fun release() {
        image=null; imageShader=null; shader=null
        lensPaint.shader=null; last=0L; session=-1L
        highlight.reset(); scaleX.reset(); scaleY.reset()
    }

    private fun shapeOf(drawable:Drawable?):Drawable? = when(drawable) {
        is GradientDrawable -> drawable
        is DrawableWrapper -> shapeOf(drawable.drawable)
        is DrawableContainer -> shapeOf(drawable.current)
        is LayerDrawable -> (0 until drawable.numberOfLayers).asSequence()
            .filter { drawable.getId(it)!=android.R.id.mask }
            .mapNotNull { shapeOf(drawable.getDrawable(it)) }.firstOrNull()
        else -> null
    }

    private fun resolve(drawable:Drawable, width:Float,height:Float,left:Float,top:Float):Boolean {
        val shape=shapeOf(drawable)
        val nativeBounds=shape?.bounds?.takeUnless { it.isEmpty } ?: drawable.bounds
        bounds.set(nativeBounds)
        if(bounds.isEmpty || bounds.left<left || bounds.top<top ||
            bounds.right>left+width || bounds.bottom>top+height) return false
        val radiusLimit=minOf(bounds.width(),bounds.height())/2f
        if(shape is GradientDrawable) {
            val corners=shape.cornerRadii
            when {
                shape.shape==GradientDrawable.OVAL -> shapeRadii.fill(radiusLimit)
                shape.shape!=GradientDrawable.RECTANGLE -> return false
                corners!=null && corners.size==8 -> corners.forEachIndexed { i,v ->
                    shapeRadii[i]=v.coerceIn(0f,radiusLimit)
                }
                else -> shapeRadii.fill(shape.cornerRadius.coerceIn(0f,radiusLimit))
            }
        } else {
            outline.setEmpty()
            drawable.getOutline(outline)
            if(!outline.getRect(outlineRect) || outlineRect.isEmpty || outline.radius<0f) return false
            bounds.set(outlineRect)
            if(bounds.left<left || bounds.top<top || bounds.right>left+width || bounds.bottom>top+height) return false
            shapeRadii.fill(outline.radius.coerceIn(0f,minOf(bounds.width(),bounds.height())/2f))
        }
        // Never invent a circular silhouette for an unknown or empty background.
        return !bounds.isEmpty && shapeRadii.all { it.isFinite() }
    }

    fun draw(canvas:Canvas, view:View, root:View, drawable:Drawable?,
             width:Float,height:Float,left:Float,top:Float,alpha:Float,
             pressed:Boolean,tint:Float):Boolean {
        if(alpha<=0f || width<=0f || height<=0f || drawable==null) return false
        val wallpaper=PinWallpaperSource.blurred(root) ?: return false
        if(!resolve(drawable,width,height,left,top)) return false
        val optics=shader ?: runCatching { LiquidGlassShader.create() }.getOrNull()?.also { shader=it }
            ?: return false
        val source=imageShader?.takeIf { image===wallpaper } ?: BitmapShader(
            wallpaper,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
            filterMode=BitmapShader.FILTER_MODE_LINEAR
        }.also { image=wallpaper; imageShader=it }
        val now=SystemClock.uptimeMillis()
        if(session!=PinWallpaperSource.session) {
            session=PinWallpaperSource.session; last=0L
            highlight.reset(); scaleX.reset(); scaleY.reset()
        }
        val animate=ValueAnimator.areAnimatorsEnabled()
        val dt=if(last==0L || now-last>48L) 1f/120f else ((now-last)/1000f).coerceIn(0f,.033f)
        last=now
        val target=if(pressed)1f else 0f
        if(animate) {
            val a=highlight.advance(target,dt)
            val b=scaleX.advance(target,dt)
            val c=scaleY.advance(target,dt)
            if(a||b||c)view.postInvalidateOnAnimation()
        } else {
            highlight.value=target; scaleX.value=target; scaleY.value=target
            highlight.velocity=0f; scaleX.velocity=0f; scaleY.velocity=0f
        }
        // Source LiquidButton: lerp(1,1+4dp/height,pressProgress).
        // Apply to material only, never native key labels or hit region.
        val density=view.resources.displayMetrics.density
        val bw=bounds.width(); val bh=bounds.height()
        val growth=4f*density/bh
        val sx=(1f+growth*scaleX.value).coerceIn(.94f,1.15f)
        val sy=(1f+growth*scaleY.value).coerceIn(.94f,1.15f)
        val w=(bw*sx).coerceAtMost(width)
        val h=(bh*sy).coerceAtMost(height)
        val x=(bounds.centerX()-w/2f).coerceIn(left,left+width-w)
        val y=(bounds.centerY()-h/2f).coerceIn(top,top+height-h)
        for(i in 0..3) {
            shapeRadii[i*2]=(shapeRadii[i*2]*w/bw).coerceAtMost(w/2f)
            shapeRadii[i*2+1]=(shapeRadii[i*2+1]*h/bh).coerceAtMost(h/2f)
            radii[i]=minOf(shapeRadii[i*2],shapeRadii[i*2+1])
        }
        val displayRoot=root.rootView
        view.getLocationOnScreen(loc)
        displayRoot.getLocationOnScreen(rootLoc)
        val sw=displayRoot.width.toFloat().coerceAtLeast(root.width.toFloat())
        val sh=displayRoot.height.toFloat().coerceAtLeast(root.height.toFloat())
        val zoom=maxOf(sw/wallpaper.width,sh/wallpaper.height)
        matrix.setScale(zoom,zoom)
        matrix.postTranslate(rootLoc[0]+(sw-wallpaper.width*zoom)/2f-loc[0]-x,
            rootLoc[1]+(sh-wallpaper.height*zoom)/2f-loc[1]-y)
        source.setLocalMatrix(matrix)
        // The shared shader's non-crystal branch retains original GlassLayer
        // bend^3, .06 dispersion, 1.15 saturation and 2.5px rim.
        val style=LiquidGlassStyle(refraction=1f,reflection=1f,rim=1f,shadow=1f,
            crystal=false,overlay=false)
        // Prepare the actual lens before suppressing the stock drawable.
        if(!runCatching {
            optics.setInputShader("image",source)
            LiquidGlassShader.update(optics,0f,0f,w,h,radii,0x20000000,style)
            true
        }.getOrDefault(false))return false
        val saved=canvas.save()
        try {
            canvas.clipRect(left,top,left+width,top+height)
            canvas.translate(x,y)
            path.rewind()
            path.addRoundRect(0f,0f,w,h,shapeRadii,Path.Direction.CW)
            lensPaint.shader=optics
            lensPaint.alpha=(alpha*255f).roundToInt().coerceIn(0,255)
            canvas.drawPath(path,lensPaint)
            // This is the original PressHighlight implementation from the ZIP.
            // Centered highlight only; do not capture pointer coordinates.
            PressHighlight.draw(canvas,path,w,h,w/2f,h/2f,
                highlight.value.coerceIn(0f,1f)*alpha)
        } finally {
            lensPaint.shader=null
            canvas.restoreToCount(saved)
        }
        return true
    }
}
