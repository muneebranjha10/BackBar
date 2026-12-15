package com.backbar.crystal.xposed.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import kotlin.math.roundToInt

/** Glyph-alpha refraction. The selected clock shape (native snapshot or
 * imported font) is the mask; only the wallpaper is sampled. No screenshot
 * or native clock state change. Cache the mask until the clock changes. */
internal class ClockGlassMaterial {
    private var mask:Bitmap?=null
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
        if(mask==null || key!=cacheKey) {
            val scale=minOf(1f,2048f/maxOf(w,h))
            val mw=(w*scale).roundToInt().coerceAtLeast(1)
            val mh=(h*scale).roundToInt().coerceAtLeast(1)
            val bitmap=Bitmap.createBitmap(mw,mh,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            canvas.scale(mw.toFloat()/w,mh.toFloat()/h)
            drawMask(canvas)
            mask=bitmap;key=cacheKey
            maskShader=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
                filterMode=BitmapShader.FILTER_MODE_LINEAR
                setLocalMatrix(Matrix().apply {setScale(w.toFloat()/mw,h.toFloat()/mh)})
            }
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
        shader.setInputShader("glyph",maskShader!!)
        shader.setFloatUniform("density",d.coerceAtLeast(1f))
        shader.setFloatUniform("phase",wallpaperAlpha.coerceIn(0f,1f))
        paint.shader=shader;paint.alpha=(opacity.coerceIn(0f,1f)*255f).toInt()
        c.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint)
        return true
    }
    fun clear() {
        paint.shader=null;runtime=null;mask=null;maskShader=null;key=null
        homeBitmap=null;lockBitmap=null;homeShader=null;lockShader=null
    }
    private companion object {
        const val SOURCE="""
uniform shader glyph;
uniform shader home;
uniform shader lock;
uniform float density;
uniform float phase;
half4 sampleWallpaper(float2 p) {
    return mix(home.eval(p),lock.eval(p),half(phase));
}
half4 main(float2 p) {
    half4 m=glyph.eval(p);
    if(m.a<=0.001) return half4(0);
    float e=density*1.7;
    float2 g=float2(
        glyph.eval(p+float2(e,0)).a-glyph.eval(p-float2(e,0)).a,
        glyph.eval(p+float2(0,e)).a-glyph.eval(p-float2(0,e)).a);
    float edge=clamp(length(g),0.0,1.0);
    float2 normal=g/max(length(g),0.001);
    float2 displacement=normal*density*4.2*edge;
    half4 center=sampleWallpaper(p+displacement);
    half4 red=sampleWallpaper(p+displacement*1.17);
    half4 blue=sampleWallpaper(p+displacement*.83);
    half3 optical=half3(red.r,center.g,blue.b);
    half3 original=m.rgb/max(m.a,half(.001));
    float light=dot(normal,normalize(float2(-.6,-.8)));
    half3 base=mix(optical,original,half(.50));
    base=mix(base,half3(1),half(edge*(.15+.28*max(light,0.0))));
    base*=half(1.0-.18*edge*max(-light,0.0));
    return half4(clamp(base,half3(0),half3(1))*m.a,m.a);
}
"""
    }
}
