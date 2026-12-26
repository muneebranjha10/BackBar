package com.backbar.crystal.xposed.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import kotlin.math.roundToInt

/** Glyph-alpha refraction. The selected clock shape (native snapshot or
 * imported font) is the mask; only the wallpaper is sampled. No screenshot
 * or native clock state change. Cache the mask until the clock changes. */
internal class ClockGlassMaterial {
    private var field:ClockMask?=null
    private var fieldDensity=0f
    private var maskShader:BitmapShader?=null
    private var key:Any?=null
    private var runtime:RuntimeShader?=null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix=Matrix()
    private var homeBitmap:Bitmap?=null
    private var lockBitmap:Bitmap?=null
    private var homeShader:BitmapShader?=null
    private var lockShader:BitmapShader?=null
    fun draw(c:Canvas,w:Int,h:Int,d:Float,shift:Float,wallpaperAlpha:Float,opacity:Float,
        home:BackdropFrame?,lock:BackdropFrame?,cacheKey:Any,drawMask:(Canvas)->Unit):Boolean {
        if(!c.isHardwareAccelerated || w<=0 || h<=0 || opacity<=0f)return false
        val a=home?.takeUnless {it.bitmap.isRecycled || it.screenRect.isEmpty}
        val b=lock?.takeUnless {it.bitmap.isRecycled || it.screenRect.isEmpty}
        if(a==null && b==null)return false
        // A missing home texture must not be substituted with a lock image
        // while the sheet is still transparent, and vice versa.
        if(a==null && wallpaperAlpha<.98f || b==null && wallpaperAlpha>.02f)return false
        val first=a ?: b!!;val second=b ?: a!!
        val density=d.coerceAtLeast(1f)
        val edge=6f*density
        if(field==null || key!=cacheKey || fieldDensity!=density) {
            val scale=minOf(1f,2048f/maxOf(w,h))
            val mw=(w*scale).roundToInt().coerceAtLeast(1)
            val mh=(h*scale).roundToInt().coerceAtLeast(1)
            val bitmap=Bitmap.createBitmap(mw,mh,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            canvas.scale(mw.toFloat()/w,mh.toFloat()/h)
            drawMask(canvas)
            val nextField=ClockMasks.build(w,h,edge) {
                it.drawBitmap(bitmap,null,RectF(0f,0f,w.toFloat(),h.toFloat()),Paint(Paint.FILTER_BITMAP_FLAG))
            } ?: return false
            maskShader=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
                filterMode=BitmapShader.FILTER_MODE_LINEAR
                setLocalMatrix(Matrix().apply {setScale(w.toFloat()/mw,h.toFloat()/mh)})
            }
            field=nextField;fieldDensity=density;key=cacheKey
        }
        val shader=runtime ?: RuntimeShader(SOURCE).also {runtime=it}
        if(homeBitmap!==first.bitmap || homeShader==null) {
            homeBitmap=first.bitmap
            homeShader=BitmapShader(first.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                .apply {filterMode=BitmapShader.FILTER_MODE_LINEAR}
        }
        if(lockBitmap!==second.bitmap || lockShader==null) {
            lockBitmap=second.bitmap
            lockShader=BitmapShader(second.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                .apply {filterMode=BitmapShader.FILTER_MODE_LINEAR}
        }
        fun bind(name:String,source:BackdropFrame,sampler:BitmapShader,offset:Float) {
            matrix.setScale(source.screenRect.width().toFloat()/source.bitmap.width,
                source.screenRect.height().toFloat()/source.bitmap.height)
            matrix.postTranslate(source.screenRect.left.toFloat(),source.screenRect.top-offset)
            sampler.setLocalMatrix(matrix)
            shader.setInputShader(name,sampler)
        }
        bind("home",first,homeShader!!,if(a!=null)shift else 0f)
        bind("lock",second,lockShader!!,if(b!=null)0f else shift)
        shader.setInputShader("clock",maskShader!!)
        LiquidGlassEngine.bind(shader,field!!,edge,6.5f*density,1f,1f,.40f)
        shader.setFloatUniform("phase",wallpaperAlpha.coerceIn(0f,1f))
        paint.shader=shader;paint.alpha=(opacity.coerceIn(0f,1f)*255f).toInt()
        c.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint)
        return true
    }
    fun clear() {
        paint.shader=null;runtime=null;field=null;maskShader=null;key=null
        homeBitmap=null;lockBitmap=null;homeShader=null;lockShader=null
    }
    private companion object {
        const val SOURCE="""
            uniform shader clock;
            uniform shader home;
            uniform shader lock;
            uniform float phase;
            half3 backdrop(float2 p) {
                if (phase <= 0.0) return home.eval(p).rgb;
                if (phase >= 1.0) return lock.eval(p).rgb;
                return mix(home.eval(p).rgb, lock.eval(p).rgb, half(phase));
            }
        """ + LiquidGlassEngine.PASS
    }
}
