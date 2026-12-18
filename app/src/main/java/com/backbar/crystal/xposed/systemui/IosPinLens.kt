/*
 * Copyright 2025 Kyant, Apache-2.0
 * Adapted from AndroidLiquidGlass 2.0.1, internal/Shaders.kt and LiquidButton.kt.
 * Circular distance field, nine-tap blur, press-dependent lens and vibrancy
 * combined for an Android Canvas background. No window or view-tree capture.
 * License in assets/licenses/android_liquid_glass_apache.txt.
 */
package com.backbar.crystal.xposed.systemui

import android.graphics.RuntimeShader

internal object IosPinLens {
    fun make() = RuntimeShader(SOURCE)
    const val SOURCE = """
uniform shader content;
uniform float radius;
uniform float density;
uniform float press;

half4 main(float2 p) {
    float2 v = p - float2(radius);
    float len = length(v);
    float edge = min(12.0 * density, radius * 0.88);
    float u = clamp(1.0 - (radius - len) / edge, 0.0, 1.0);
    float curve = 1.0 - sqrt(max(0.0, 1.0 - u * u));
    float bend = min(24.0 * density, radius * 0.90) * (1.0 - 0.35 * press);
    float2 q = p - v * (curve * bend / max(0.01, len));
    float2 x = float2(2.0 * density, 0.0);
    float2 y = x.yx;
    half4 c = content.eval(q) * 0.25;
    c += (content.eval(q+x) + content.eval(q-x) +
          content.eval(q+y) + content.eval(q-y)) * 0.125;
    c += (content.eval(q-x-y) + content.eval(q+x-y) +
          content.eval(q-x+y) + content.eval(q+x+y)) * 0.0625;
    float luma = dot(float3(c.rgb), float3(0.2126, 0.7152, 0.0722));
    float3 rgb = mix(float3(luma), float3(c.rgb), 1.28);
    float glint = max(0.0, 1.0 - length(v / radius + float2(0.24, 0.36)));
    rgb += (float3(1.0) - rgb) * ((0.08 + 0.15 * glint) * press);
    return half4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""
}
