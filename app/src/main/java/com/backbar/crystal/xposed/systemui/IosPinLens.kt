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
    float r = length(v) / radius;
    float rim = smoothstep(0.44, 1.0, r);
    // Flatten the radial derivative near the lip to stretch details along
    // the bevel. Bound it above zero so the wallpaper never folds back.
    float u = min(0.93, 0.93 * r);
    float curve = 1.0 - sqrt(max(0.0, 1.0 - u * u));
    float zoom = 0.94 - 0.115 * press;
    float2 q = float2(radius) + v * (zoom - (0.30 - 0.04 * press) * curve);

    // Keep detail through the center. Soften the outer shell and increase
    // diffusion slightly during contact. Limit the footprint on small keys.
    float blur = min(0.055 * radius, density * (0.47 + 0.62 * rim + 0.43 * press));
    float2 x = float2(blur, 0.0);
    float2 y = x.yx;
    half4 c = content.eval(q) * 0.25;
    c += (content.eval(q+x) + content.eval(q-x) +
          content.eval(q+y) + content.eval(q-y)) * 0.125;
    c += (content.eval(q-x-y) + content.eval(q+x-y) +
          content.eval(q-x+y) + content.eval(q+x+y)) * 0.0625;
    float3 base = float3(c.rgb);
    float luma = dot(base, float3(0.2126, 0.7152, 0.0722));
    float3 rgb = clamp(mix(float3(luma), base, 1.13 + 0.15 * press), 0.0, 1.0);
    // Brighten local wallpaper hues, keeping the contrast of dark veins.
    // The soft shoulder preserves highlights when the wallpaper is light.
    float3 headroom = float3(1.0) - rgb;
    rgb += headroom * (0.012 + press * (0.035 + 1.06 * rgb));
    float caustic = 1.0 - smoothstep(0.0, 0.15, abs(r - 0.89));
    rgb += (float3(1.0) - rgb) * (0.045 + 0.09 * press) * caustic;
    return half4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""
}
