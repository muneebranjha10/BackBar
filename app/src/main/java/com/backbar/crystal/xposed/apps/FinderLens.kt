package com.backbar.crystal.xposed.apps

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.WindowManager

/** Refract only the row's own background. Never record launcher children, IME or results. */
internal class FinderLens {
    private val node = RenderNode("Finder optical layer")
    private val shader = RuntimeShader(OPTICS)
    private val blur = RenderEffect.createBlurEffect(3f,3f,Shader.TileMode.CLAMP)
    private val path = Path()
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var lastH = 0f
    private var lastW = 0f
    fun draw(c: Canvas, host: View, source: Drawable?, w: Float, h: Float, alpha: Float, offset: Float) {
        if (!c.isHardwareAccelerated || w < 2 || h < 2 || alpha <= 0) return
        val d = host.resources.displayMetrics.density
        if (lastW != w || lastH != h) {
            path.rewind()
            path.addRoundRect(0f,0f,w,h,h/2,h/2,Path.Direction.CW)
            border.strokeWidth = d*1.25f
            border.shader = LinearGradient(0f,0f,0f,h,
                intArrayOf(0x55ffffff,0x11ffffff,0x09ffffff,0x48ffffff),
                floatArrayOf(0f,.23f,.76f,1f),Shader.TileMode.CLAMP)
            shader.setFloatUniform("size",w,h)
            node.setRenderEffect(RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader,"backdrop"),blur))
            lastW = w
            lastH = h
        }
        val save = c.save()
        try {
            c.clipPath(path)
            val flags = (host.rootView.layoutParams as? WindowManager.LayoutParams)?.flags
            if (source != null && flags != null && flags and WindowManager.LayoutParams.FLAG_SECURE == 0) {
                val width = kotlin.math.ceil(w).toInt()
                val height = kotlin.math.ceil(h).toInt()
                node.setPosition(0,0,width,height)
                val layer = node.beginRecording(width,height)
                try {
                    layer.translate(-offset,(h-host.height)*.5f)
                    source.draw(layer)
                } finally { node.endRecording() }
                node.alpha = alpha*.29f
                c.drawRenderNode(node)
            }
            border.alpha = (255*alpha).toInt().coerceIn(0,255)
            c.drawPath(path,border)
        } finally { c.restoreToCount(save) }
    }
    fun release() = node.discardDisplayList()
    private companion object {
        const val OPTICS = """
uniform shader backdrop;
uniform float2 size;
half4 main(float2 p) {
    float r = size.y * .5;
    float2 q = p - size * .5;
    float a = max(size.x * .5 - r, 0.);
    float2 v = q - float2(clamp(q.x,-a,a),0.);
    float m = max(length(v),.001);
    float edge = smoothstep(.52,1.,m/r);
    float2 u = p - v/m * (r*.18*edge);
    return backdrop.eval(clamp(u,float2(.5),size-.5));
}
"""
    }
}
