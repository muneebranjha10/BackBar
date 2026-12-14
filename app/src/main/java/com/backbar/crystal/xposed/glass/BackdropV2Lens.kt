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
        width: Float, height: Float, radii: FloatArray, lensHeight: Float, amount: Float): Boolean {
        if (!canvas.isHardwareAccelerated || frame.bitmap.isRecycled || frame.screenRect.isEmpty ||
            width <= 0f || height <= 0f || lensHeight <= 0f || amount <= 0f) return false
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
        lens.setFloatUniform("refractionAmount", -amount)
        lens.setFloatUniform("depthEffect", 0f)
        lens.setFloatUniform("chromaticAberration", .20f)
        paint.shader = lens
        canvas.drawPath(clip, paint)
        return true
    }

    private companion object {
        const val SOURCE = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;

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
    if (-sd >= refractionHeight) return half4(0.0);
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 g = gradSdRoundedRect(centeredCoord, halfSize, gradRadius)
        + depthEffect * centeredCoord / max(length(centeredCoord), 0.0001);
    float2 grad = g / max(length(g), 0.0001);
    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration *
        ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;
    half4 color = half4(0.0);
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
    // Feather the inward boundary, so an asynchronously sampled wallpaper
    // never leaves a hard rectangular texture seam against native content.
    float coverage = 1.0 - smoothstep(refractionHeight * 0.20, refractionHeight, -sd);
    return color * half(coverage);
}"""
    }
}
