// Glasmio 0.1.7 NativeGlassRefraction.kt, Copyright 2026 NEORUAA, Apache-2.0.
// Adapted for Canvas input, premultiplied color and LiquidBar surface geometry.
/*
   Copyright 2025 Kyant

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
 */

package com.backbar.crystal.xposed.systemui

// Rounded field adapted from AndroidLiquidGlass tag 2.0.1,
// backdrop/internal/Shaders.kt. Android Canvas binding is LiquidBar's adapter.
internal const val NativeToggleLens = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;


float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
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
        float2 v = max(cornerCoord, 0.0);
        return sign(coord) * v / max(length(v), .0001);
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}


float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
}
half4 nativeGlassSample(float2 p, float radius) { return content.eval(p); }

float3 nativeGlassStraightColor(half4 color) {
    float3 rgb = float3(color.rgb);
    rgb = float3(abs(rgb.r) < 0.000001 ? 0.0 : rgb.r,
        abs(rgb.g) < 0.000001 ? 0.0 : rgb.g, abs(rgb.b) < 0.000001 ? 0.0 : rgb.b);
    return rgb / max(float(color.a), 0.000001);
}
half4 nativeGlassAberrate(float2 coordinate, float2 delta, float radius) {
    float3 result = float3(0.0);
    float alpha = 0.0;
    for (int band = 0; band < 7; ++band) {
        float offset = (3.0 - float(band)) * (1.0 / 3.0);
        half4 sampleColor = nativeGlassSample(coordinate + delta * offset, radius);
        float3 s = nativeGlassStraightColor(sampleColor);
        float rw = max(1.0 - float(band) * (1.0 / 3.0), 0.0) * 0.5;
        float gw = max(1.0 - abs(float(band) - 3.0) * (1.0 / 3.0), 0.0) * (1.0 / 3.0);
        float bw = max(1.0 - float(6 - band) * (1.0 / 3.0), 0.0) * 0.5;
        result += float3(s.r * rw, s.g * gw, s.b * bw);
        alpha += float(sampleColor.a);
    }
    alpha /= 7.0;
    // Android Canvas expects premultiplied RGBA for translucent sources.
    return half4(clamp(result, 0.0, 1.0) * alpha, alpha);
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = nativeGlassDisplacement(sd, 1.0 / max(refractionHeight, .001), refractionAmount);
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 g = gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * centeredCoord / max(length(centeredCoord), .0001);
    float2 grad = g / max(length(g), .0001);

    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color = half4(0.0);

    color = nativeGlassAberrate(refractedCoord, dispersedCoord, 0.0);

    return color;
}"""
internal const val NativeToggleAmbient = """
uniform float2 size;
uniform float4 cornerRadii;
uniform float angle;
uniform float falloff;


float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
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
        float2 v = max(cornerCoord, 0.0);
        return sign(coord) * v / max(length(v), .0001);
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);

    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float2 normal = float2(cos(angle), sin(angle));
    float d = dot(grad, normal);
    float intensity = pow(abs(d), falloff);
    float t = step(0.0, d);
    return half4(t, t, t, 1.0) * intensity;
}"""
