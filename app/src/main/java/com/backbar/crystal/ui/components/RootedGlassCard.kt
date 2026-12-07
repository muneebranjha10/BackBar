package com.backbar.crystal.ui.components

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.min

// Ported from S23_Hype/iOSVolume AmoledGlass.kt (rooted module).
/** Cached gradients keep long settings pages cheap to scroll. */
internal class RootedGlassCard(private val density: Float, private val radiusDp: Float,
                        private val raised: Boolean): Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val rim = RectF()
    private var body: Shader? = null
    private var edge: Shader? = null
    private var sheen: Shader? = null
    private var opacity = 255
    private var filter: ColorFilter? = null

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        rect.set(bounds)
        rim.set(rect); rim.inset(density*.55f,density*.55f)
        if (rect.isEmpty) return
        val colors = if (raised) intArrayOf(0xff222630.toInt(),0xff101116.toInt(),0xff0c0d11.toInt(),0xff191923.toInt())
            else intArrayOf(0xff17191f.toInt(),0xff0c0d10.toInt(),0xff09090b.toInt(),0xff14151a.toInt())
        body = LinearGradient(rect.left,rect.top,rect.right,rect.bottom,colors,floatArrayOf(0f,.26f,.70f,1f),Shader.TileMode.CLAMP)
        edge = LinearGradient(rect.left,rect.top,rect.right,rect.bottom,
            intArrayOf(0x88e0ebff.toInt(),0x20ffffff,0x14ffffff,0x668ea0c4),floatArrayOf(0f,.25f,.64f,1f),Shader.TileMode.CLAMP)
        sheen = RadialGradient(rect.left+rect.width()*.18f,rect.top,rect.width().coerceAtLeast(1f)*.80f,
            intArrayOf(if(raised)0x257a9cdb else 0x107b9edc,0x00000000),null,Shader.TileMode.CLAMP)
    }
    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        val radius = (radiusDp*density).coerceAtMost(min(rect.width(),rect.height())*.5f)
        paint.color = Color.WHITE;paint.alpha=opacity;paint.colorFilter=filter;paint.style=Paint.Style.FILL
        paint.shader=body;canvas.drawRoundRect(rect,radius,radius,paint)
        paint.shader=sheen;canvas.drawRoundRect(rect,radius,radius,paint)
        if(!rim.isEmpty){
            paint.shader=edge;paint.style=Paint.Style.STROKE;paint.strokeWidth=density*.85f
            canvas.drawRoundRect(rim,(radius-density*.55f).coerceAtLeast(0f),(radius-density*.55f).coerceAtLeast(0f),paint)
        }
        paint.shader=null;paint.style=Paint.Style.FILL
    }
    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds,(radiusDp*density).coerceAtMost(min(bounds.width(),bounds.height())*.5f))
        outline.alpha=opacity/255f
    }
    override fun setAlpha(alpha: Int) { opacity=alpha.coerceIn(0,255);invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { filter=colorFilter;invalidateSelf() }
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

