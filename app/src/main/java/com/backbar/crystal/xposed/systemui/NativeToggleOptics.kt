package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import com.backbar.crystal.ui.components.liquid.ToggleSpec
import com.backbar.crystal.domain.model.GlobalGlassTint
import kotlin.math.PI
import kotlin.math.ceil

/**
 * Glasmio spectral lens and Kyant ambient rim on a native Canvas.
 * The host backdrop is approximated from its parent color and exact local track;
 * never captures or reads screen pixels. No GPU shader allocated for idle thumb.
 */
internal class NativeToggleOptics {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimPath = android.graphics.Path()
    private val lens by lazy { RuntimeShader(NativeToggleLens) }
    private val ambient by lazy { RuntimeShader(NativeToggleAmbient) }
    private val content by lazy { RuntimeShader(TRACK_CONTENT) }

    fun draw(canvas: Canvas, left: Float, top: Float, width: Float, height: Float,
             fraction: Float, pressProgress: Float, scaleX: Float, scaleY: Float, velocity: Float,
             track: Int, background: Int, alpha: Float, rtl: Boolean, viewWidth: Float, viewHeight: Float,
             glassTint: Float = 0f) {
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return
        val unit = width / ToggleSpec.TRACK_W
        val thumbW = ToggleSpec.THUMB_W * unit
        val thumbH = ToggleSpec.THUMB_H * unit
        val progress = pressProgress.coerceIn(0f, 1f)
        val physical = if (rtl) 1f - fraction else fraction
        val cx = left + (ToggleSpec.PADDING + ToggleSpec.TRAVEL * physical + ToggleSpec.THUMB_W/2f)*unit
        val cy = top + height/2f
        val v = velocity / ToggleSpec.VELOCITY_DIVISOR
        val sx = (scaleX / (1f-(v*ToggleSpec.VELOCITY_X).coerceIn(-ToggleSpec.MAX_STRETCH, ToggleSpec.MAX_STRETCH)))
            .coerceIn(.7f, 2f)
        val sy = (scaleY * (1f-(v*ToggleSpec.VELOCITY_Y).coerceIn(-ToggleSpec.MAX_STRETCH, ToggleSpec.MAX_STRETCH)))
            .coerceIn(.7f, 2f)
        // Avoid painting over adjacent labels when a host supplies a narrow control.
        val safeX = minOf(sx, (2f*minOf(cx,viewWidth-cx)/thumbW).coerceAtLeast(1f))
        val safeY = minOf(sy, (2f*minOf(cy,viewHeight-cy)/thumbH).coerceAtLeast(1f))
        val radius = thumbH/2f
        val save = canvas.save()
        try {
            canvas.translate(cx, cy)
            canvas.scale(safeX, safeY)
            canvas.translate(-thumbW/2f, -thumbH/2f)
            if (progress > ToggleSpec.VISIBLE_PRESS) {
                val tx = ToggleSpec.TRACK_SCALE_X_START +
                    (ToggleSpec.TRACK_SCALE_END-ToggleSpec.TRACK_SCALE_X_START)*progress
                val ty = (ToggleSpec.TRACK_SCALE_END*progress).coerceAtLeast(.001f)
                content.setFloatUniform("thumbSize", thumbW, thumbH)
                content.setFloatUniform("trackSize", width, height)
                content.setFloatUniform("trackCenter", (left+width/2f-cx)/safeX, (top+height/2f-cy)/safeY)
                content.setFloatUniform("trackScale", tx/safeX, ty/safeY)
                content.setColorUniform("trackColor", track)
                content.setColorUniform("baseColor", background)
                lens.setInputShader("content", content)
                lens.setFloatUniform("size", thumbW, thumbH)
                lens.setFloatUniform("offset", 0f, 0f)
                lens.setFloatUniform("cornerRadii", radius, radius, radius, radius)
                lens.setFloatUniform("refractionHeight", ToggleSpec.LENS_HEIGHT*unit*progress)
                lens.setFloatUniform("refractionAmount", -ToggleSpec.LENS_AMOUNT*unit*progress)
                lens.setFloatUniform("depthEffect", 0f)
                lens.setFloatUniform("chromaticAberration", 1f)
                paint.shader = lens
                paint.color = Color.WHITE
                paint.alpha = (255*alpha).toInt().coerceIn(0,255)
                canvas.drawRoundRect(0f,0f,thumbW,thumbH,radius,radius,paint)
                paint.shader = null
            }
            paint.color = Color.WHITE
            paint.alpha = (255*alpha*GlobalGlassTint.opacity(1f-progress,glassTint)).toInt().coerceIn(0,255)
            canvas.drawRoundRect(0f,0f,thumbW,thumbH,radius,radius,paint)
            if (progress > ToggleSpec.VISIBLE_PRESS) {
                ambient.setFloatUniform("size",thumbW,thumbH)
                ambient.setFloatUniform("cornerRadii",radius,radius,radius,radius)
                ambient.setFloatUniform("angle",(PI/4).toFloat())
                ambient.setFloatUniform("falloff",1f)
                val rim = canvas.save()
                try {
                    val path = rimPath.apply { rewind(); addRoundRect(0f,0f,thumbW,thumbH,radius,radius,android.graphics.Path.Direction.CW) }
                    canvas.clipPath(path)
                    rimPaint.shader = ambient
                    rimPaint.color = Color.WHITE
                    rimPaint.alpha = (255*.38f*alpha*progress).toInt().coerceIn(0,255)
                    rimPaint.strokeWidth = 2f*ceil(.5f*unit)
                    canvas.drawRoundRect(0f,0f,thumbW,thumbH,radius,radius,rimPaint)
                } finally { canvas.restoreToCount(rim) }
            }
        } finally { paint.shader = null; canvas.restoreToCount(save) }
    }

    private companion object {
        // The same capsule track geometry reconstructed as a tiny analytical shader.
        const val TRACK_CONTENT = """
            uniform float2 thumbSize;
            uniform float2 trackSize;
            uniform float2 trackCenter;
            uniform float2 trackScale;
            layout(color) uniform half4 trackColor;
            layout(color) uniform half4 baseColor;
            half4 main(float2 p) {
                float2 q = (p - thumbSize * 0.5 - trackCenter) / trackScale;
                float radius = trackSize.y * 0.5;
                float2 d = abs(q) - (trackSize * 0.5 - float2(radius));
                float sd = length(max(d, 0.0)) + min(max(d.x,d.y),0.0) - radius;
                half coverage = half(1.0 - smoothstep(-0.5,0.5,sd));
                return mix(baseColor, half4(trackColor.rgb,1.0), coverage * trackColor.a);
            }
        """
    }
}
