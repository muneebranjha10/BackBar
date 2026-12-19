/*
 * Copyright 2025 Kyant
 * Licensed under the Apache License, Version 2.0
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Adapted from AndroidLiquidGlass 2.0.2 (Backdrop),
 * internal/Shaders.kt: RoundedRectSDF and RoundedRectRefractionWithDispersionShaderString.
 * Changes: Android Canvas/BitmapShader host, guarded input range, independent
 * wallpaper X/Y mapping. License: assets/licenses/android_liquid_glass_apache.txt.
 */
package com.backbar.crystal.xposed.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader

/** Original Kyant circle-map refraction and seven-sample spectral dispersion. */
internal class BackdropV2Lens {
    private val lens = RuntimeShader(SOURCE)
    private val matrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bitmap: Bitmap? = null
    private var texture: BitmapShader? = null

    fun draw(canvas: Canvas, clip: Path, frame: BackdropFrame, screenX: Float, screenY: Float,
        width: Float, height: Float, radii: FloatArray, lensHeight: Float, amount: Float,
        continuousEdge: Boolean = false, fast: Boolean = false, opacity: Float = 1f,
        credentialCapsule: Boolean = false, dispersionOverride: Float? = null, clearCover: Boolean = false,
        pill: Boolean = false, liveBlur: Boolean = false): Boolean {
        if (!canvas.isHardwareAccelerated || frame.bitmap.isRecycled || frame.screenRect.isEmpty ||
            width <= 0f || height <= 0f || lensHeight <= 0f || amount <= 0f || !opacity.isFinite()) return false
        if (opacity <= 0f) return true
        val content = texture?.takeIf { bitmap === frame.bitmap } ?: BitmapShader(
            frame.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP
        ).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }.also {
            bitmap = frame.bitmap
            texture = it
        }
        // Unlike the former isotropic mapping, preserve both surface axes.
        matrix.setScale(frame.screenRect.width().toFloat() / frame.bitmap.width,
            frame.screenRect.height().toFloat() / frame.bitmap.height)
        matrix.postTranslate(frame.screenRect.left - screenX, frame.screenRect.top - screenY)
        content.setLocalMatrix(matrix)
        lens.setInputShader("content", content)
        lens.setFloatUniform("size", width, height)
        lens.setFloatUniform("offset", 0f, 0f)
        lens.setFloatUniform("cornerRadii", radii)
        lens.setFloatUniform("refractionHeight", lensHeight)
        // Sample toward the interior, including at the physical screen
        // sides: outward sampling would clamp to one edge pixel and smear.
        // Bound the Home displacement so the smooth bevel remains monotonic.
        lens.setFloatUniform("refractionAmount", if (clearCover) -minOf(amount,lensHeight*.58f) else -amount)
        lens.setFloatUniform("depthEffect", 0f)
        lens.setFloatUniform("chromaticAberration", dispersionOverride?.coerceIn(0f,1f) ?: if (credentialCapsule) .62f else if (continuousEdge) .50f else .20f)
        lens.setFloatUniform("credentialCapsule", if (pill && liveBlur) 3f else if (pill) 2f else if (credentialCapsule) 1f else 0f)
        lens.setFloatUniform("continuousEdge", if (continuousEdge) 1f else 0f)
        lens.setFloatUniform("clearCover", if (clearCover) 1f else 0f)
        lens.setFloatUniform("fastMode", if (fast) 1f else 0f)
        paint.shader = lens
        paint.alpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        // Bottom-strip shader already computes its signed-distance mask.
        // Avoid tessellating a full-screen rounded path on the high-Hz route.
        if (continuousEdge && clearCover) {
            // Four disjoint bands enclose the full signed-distance bevel.
            // Corner arcs live entirely in the top/bottom bands. The side
            // bands meet them without gaps, overlapping alpha or a second
            // stroke. Canvas clips offscreen geometry during translation.
            val top = minOf(height*.5f,maxOf(radii[0],radii[1])+lensHeight)
            val bottom = maxOf(top,height-maxOf(radii[2],radii[3])-lensHeight)
            val side = minOf(width*.5f,lensHeight)
            canvas.drawRect(0f,0f,width,top,paint)
            canvas.drawRect(0f,bottom,width,height,paint)
            if(bottom>top) {
                canvas.drawRect(0f,top,side,bottom,paint)
                canvas.drawRect(width-side,top,width,bottom,paint)
            }
        } else if (continuousEdge) canvas.drawRect(0f, maxOf(0f,height-radii[2]-lensHeight*2.2f),width,height,paint)
        else canvas.drawPath(clip, paint)
        return true
    }

    // Drop references to the user's texture without recompiling the shader
    // on every lock/unlock transition. A transparent placeholder is never
    // used as a claim of successful refraction.
    fun clearTexture() {
        if (bitmap == null) return
        lens.setInputShader("content", emptyTexture)
        bitmap = null
        texture = null
        paint.shader = null
    }

    private companion object {
        val emptyTexture by lazy {
            BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        const val SOURCE = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;
uniform float continuousEdge;
uniform float fastMode;
uniform float credentialCapsule;
uniform float clearCover;

float radiusAt(float2 centeredCoord, float4 radii) {
    if (centeredCoord.x >= 0.0) {
        if (centeredCoord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (centeredCoord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}
float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}
float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        float2 n = max(cornerCoord, 0.0);
        return sign(coord) * n / max(length(n), 0.0001);
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}
float circleMap(float x) {
    x = clamp(x, 0.0, 1.0);
    return 1.0 - sqrt(1.0 - x * x);
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if ((credentialCapsule < 0.5 && -sd >= refractionHeight) ||
        ((continuousEdge > 0.5 || credentialCapsule > 0.5) && sd > 0.5)) return half4(0.0);
    // Fade the short vertical ends using the shader, not a rectangular clip.
    float endFade = 1.0;
    if (continuousEdge > 0.5 && clearCover < 0.5) {
        endFade = smoothstep(size.y-radius-refractionHeight*2.0,
                            size.y-radius+refractionHeight*0.25, coord.y);
        if (endFade <= 0.0) return half4(0.0);
    }
    float edgeAA = (continuousEdge > 0.5 || credentialCapsule > 0.5) ? 1.0-smoothstep(-0.5,0.5,sd) : 1.0;
    sd = min(sd, 0.0);
    float depth = clamp(-sd / refractionHeight, 0.0, 1.0);
    // Spread the bend over the glass bevel, rather than concentrating
    // nearly all distortion into a hairline at the outer boundary.
    float profile = (continuousEdge > 0.5 || credentialCapsule > 0.5)
        ? 1.0 - smoothstep(0.0, 1.0, depth)
        : circleMap(1.0 - depth);
    float d = profile * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 g = gradSdRoundedRect(centeredCoord, halfSize,
        (continuousEdge > 0.5 || credentialCapsule > 0.5) ? radius : gradRadius)
        + depthEffect * centeredCoord / max(length(centeredCoord), 0.0001);
    float2 grad = g / max(length(g), 0.0001);
    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration *
        ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;
    half4 color = half4(0.0);
    if (credentialCapsule > 2.5) {
        float2 stepX = float2(size.y*.30,0.);
        float2 stepY = stepX.yx;
        float2 focus = mix(coord,refractedCoord,.42);
        color = content.eval(focus)*half(.4) +
            (content.eval(focus+stepX)+content.eval(focus-stepX)+
             content.eval(focus+stepY)+content.eval(focus-stepY))*half(.15);
    } else if (fastMode > 0.5) {
        // Preserve the center refraction and chromatic separation with
        // three texture reads instead of seven on high-refresh displays.
        half4 center = content.eval(refractedCoord);
        half4 r = content.eval(refractedCoord + dispersedCoord * 0.5);
        half4 b = content.eval(refractedCoord - dispersedCoord * 0.5);
        color = half4(min(r.r, center.a), center.g, min(b.b, center.a), center.a);
    } else {
    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5;
    color.a += red.a / 7.0;
    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5;
    color.g += orange.g / 7.0;
    color.a += orange.a / 7.0;
    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5;
    color.g += yellow.g / 3.5;
    color.a += yellow.a / 7.0;
    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5;
    color.a += green.a / 7.0;
    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5;
    color.b += cyan.b / 3.0;
    color.a += cyan.a / 7.0;
    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0;
    color.a += blue.a / 7.0;
    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0;
    color.b += purple.b / 3.0;
    color.a += purple.a / 7.0;
    }
    // Feather the inward boundary, so an asynchronously sampled wallpaper
    // never leaves a hard rectangular texture seam against native content.
    float coverage = 1.0 - smoothstep(
        refractionHeight * (clearCover > 0.5 ? 0.42 : continuousEdge > 0.5 ? 0.52 : 0.20),
        refractionHeight, -sd);
    if (credentialCapsule > 0.5) {
        // The small glass control samples the real wallpaper. Its center
        // is lightly tinted while its curved perimeter refracts and reflects.
        // A navigation pill is clear across its whole height. Keep the
        // darker credential capsule independent from the lock screen handle.
        if (credentialCapsule < 1.5) color.rgb *= half(0.38);
        else {
            float y = clamp(coord.y / size.y, 0.0, 1.0);
            float lip = exp(-pow(abs(y-.16)*11.0,2.0)) + .66*exp(-pow(abs(y-.91)*12.0,2.0));
            float value = dot(float3(color.rgb),float3(.2126,.7152,.0722));
            float shadows = 1.-smoothstep(.02,.54,value);
            float frost = credentialCapsule > 2.5 ? .19+.19*shadows : .035+.16*shadows;
            color.rgb = mix(color.rgb, half3(color.a), half(frost+.28*lip));
        }
        coverage = 1.0;
    }
    if (continuousEdge > 0.5 || credentialCapsule > 0.5) {
        // Broad translucent bevel plus a narrow specular glint. Both use
        // the exact optical normal, with no separate painted white border.
        float facing = dot(grad, normalize(float2(-0.65, -0.76)));
        float glint = pow(abs(facing), 2.0);
        float nearRim = exp(-depth * 15.0);
        float bevelDist = (depth - 0.18) * 4.5;
        float bevel = exp(-bevelDist * bevelDist);
        float highlight = nearRim * (0.10 + (clearCover > 0.5 ? 0.19 : credentialCapsule > 0.5 ? 0.70 : 0.48) * glint)
                        + bevel * (0.035 + 0.15 * max(facing, 0.0));
        if (clearCover > 0.5) highlight *= 0.42;
        float shadeDist = (depth - 0.38) * 3.8;
        float shade = max(-facing, 0.0) * 0.10 * exp(-shadeDist * shadeDist);
        // Preserve wallpaper color. Slight saturation and soft highlight
        // produce depth rather than a flat white or gray outline.
        half luma = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
        color.rgb = clamp(mix(half3(luma), color.rgb, half(1.08)),
                          half3(0.0), half3(color.a));
        color.rgb *= half(1.0 - shade);
        color.rgb = mix(color.rgb, half3(color.a),
                        half(clamp(highlight, 0.0, 0.6)));
    }
    // Preserve the transparent body and avoid overbright duplicate icons.
    // Keep full optical coverage on the outer bevel; the inner feather
    // merges continuously into the undistorted live Home background.
    return color * half(coverage * endFade * edgeAA);
}"""
    }
}
