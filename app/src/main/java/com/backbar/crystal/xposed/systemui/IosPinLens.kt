/*
 * Copyright 2026 NEORUAA. Glasmio 0.1.7, Apache-2.0.
 * Changes for LiquidBar: specialize the Clear material to a circular Canvas key,
 * collapse the mip pyramid to one 13-tap footprint on the wallpaper, and anchor
 * the two flex glows at key center. No window recording or pointer sampling.
 * See assets/licenses/glasmio-notice.txt and glasmio-apache.txt.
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
uniform float frost;
uniform float expansion;

// Glasmio render/optics/NativeGlassRefraction.kt
float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
}

// NativeGlassMipPyramid.kt, Compute13Tap and its LOD transfer.
float nativeGlassLod(float radius) {
    float scaledRadius = max(radius, 0.0) * 1.6;
    return max(log2(scaledRadius < 2.0 ? 1.0 + scaledRadius * .5 : scaledRadius), 0.0);
}
half4 nativeMipBilinear(float2 point) { return content.eval(point); }
half4 glassBlur(float2 center, float extent) {
    // At nominal Clear radii these taps fit inside a single phone key.
    // Sample HWUI's bilinear bitmap directly instead of allocating an atlas.
    if (extent <= 0.0) return nativeMipBilinear(center);
    // A small cross filter keeps wallpaper detail at native resolution.
    if (frost > .5) {
        float2 dx = float2(extent, 0.0);
        float2 dy = dx.yx;
        return nativeMipBilinear(center) * half(.52) +
            (nativeMipBilinear(center - dx) + nativeMipBilinear(center + dx) +
             nativeMipBilinear(center - dy) + nativeMipBilinear(center + dy)) * half(.12);
    }
    float grid = exp2(nativeGlassLod(extent));
    float2 inner = float2(grid);
    float2 outer = inner * 2.0;
    float4 nativeMipKernelWeights = float4(.10546875, .0902099609375, .07708740234375, .05633544921875);
    half4 axisInner = half4(nativeMipBilinear(center + float2(0.0, -inner.y))) + half4(nativeMipBilinear(center + float2(-inner.x, 0.0)));
    axisInner = axisInner + half4(nativeMipBilinear(center + float2(0.0, inner.y)));
    axisInner = axisInner + half4(nativeMipBilinear(center + float2(inner.x, 0.0)));
    half4 value = axisInner * half(nativeMipKernelWeights.y) + half4(nativeMipBilinear(center)) * half(nativeMipKernelWeights.x);
    half4 diagonal = half4(nativeMipBilinear(center - inner)) + half4(nativeMipBilinear(center + float2(-inner.x, inner.y)));
    diagonal = diagonal + half4(nativeMipBilinear(center + float2(inner.x, -inner.y)));
    diagonal = diagonal + half4(nativeMipBilinear(center + inner));
    value = value + diagonal * half(nativeMipKernelWeights.z);
    half4 axisOuter = half4(nativeMipBilinear(center + float2(-outer.x, 0.0))) + half4(nativeMipBilinear(center + float2(0.0, -outer.y)));
    axisOuter = axisOuter + half4(nativeMipBilinear(center + float2(0.0, outer.y)));
    axisOuter = axisOuter + half4(nativeMipBilinear(center + float2(outer.x, 0.0)));
    value = value + axisOuter * half(nativeMipKernelWeights.w);
    return value;
}

// NavigationGlassFilter.kt, specialized to Clear's single inner ray.
float nativeAtlasBlurOpacity(float distance, float pointScale, float3 nativeAtlasBlurParameters) {
    float d = distance / max(pointScale, .00001);
    return d < -1.0 ? mix(nativeAtlasBlurParameters.y, nativeAtlasBlurParameters.z,
        clamp((d - nativeAtlasBlurParameters.x) / max(-1.0 - nativeAtlasBlurParameters.x, .00001), 0.0, 1.0))
        : (d < 0.0 ? mix(nativeAtlasBlurParameters.z, .5, d + 1.0) : 1.0);
}

// NavigationMaterialRenderer.kt, Clear face without roll-off, fills or tint.
float3 clearFace(float3 color) {
    float3 face = float3(1.06, .125, 1.08);
    float luminance = dot(color, float3(.2126, .7152, .0722));
    return (luminance * (face.z - face.y) + face.y) + (color - luminance) * face.x;
}

// render/highlight/NativeGlassEdges.kt and HighlightStyle.kt
float nativeHighlightStrip(float depth, float height, float curvature, float aa) {
    float u = clamp(depth / max(height, 0.000001), 0.0, 1.0);
    float profile = mix(u < 1.0 ? 1.0 : 0.0, 1.0 - u, curvature);
    return profile * clamp(depth / aa + 0.5, 0.0, 1.0)
        * clamp((height - depth) / aa + 0.5, 0.0, 1.0);
}
float nativeHighlightAngular(float alignment, float threshold) {
    return clamp((alignment - threshold) / max(1.0 - threshold, 0.000001), 0.0, 1.0);
}
float nativeHighlightBias(float coverage, float bias) {
    return coverage / max(1.0 + bias * (1.0 - coverage), 0.000001);
}
float nativeGlassShapeCoverage(float3 field, float shapeAlpha) {
    float aa = max(abs(field.y) + abs(field.z), 0.0001);
    return clamp(.5 - field.x / aa, 0.0, 1.0) * shapeAlpha;
}
float nativeGlassStrokeKeyFill(float3 field, float density, float shapeAlpha, float threshold) {
    float aa = max(abs(field.y) + abs(field.z), .0001);
    float coverage = nativeGlassShapeCoverage(field, shapeAlpha);
    float height = .5333333333333333 * density;
    // Captured height + offset == 0 and offset < 0 selects stroke_mode in the CPU builder.
    float strip = (1.0 - coverage) * clamp((height - field.x) / aa + .5, 0.0, 1.0) * shapeAlpha;
    float key = strip * nativeHighlightAngular(field.y, threshold);
    float fill = strip * nativeHighlightAngular(-field.y, threshold);
    return nativeHighlightBias(key, .5) + nativeHighlightBias(fill, .5);
}
float4 nativeGlassBackgroundCompletion(float4 coveredFace, float3 original, float3 originalFace,
    float keyFill, float faceOpacity, float colorBias) {
    if (keyFill <= .000001) return coveredFace;
    float alpha = coveredFace.a;
    float3 color = coveredFace.rgb;
    if (alpha < 1.0) {
        float3 corrected = colorBias < 0.0 ? min(originalFace, original) : max(originalFace, original);
        float3 completion = mix(original, corrected, faceOpacity * keyFill);
        color += (1.0 - alpha) * completion;
    }
    color *= 1.0 + colorBias * keyFill * (3.0 - 2.0 * color);
    float extendedAlpha = alpha + (1.0 - alpha) * keyFill;
    if (alpha < 1.0) color -= (1.0 - extendedAlpha) * original;
    // Backdrop-relative RGB may be signed. Coverage and completion must not clamp it.
    return float4(color, extendedAlpha);
}
float nativeCasdfHighlightCoverage(float signedDistance, float2 gradient,
    float height, float angle, float curvature, float normalStrength) {
    float depth = -signedDistance;
    if (depth < -5.0 || normalStrength <= 0.0) return 0.0;
    float2 normal = normalize(gradient);
    float aa = max(abs(normal.x) + abs(normal.y), 0.0001);
    float alignment = dot(normal, float2(sin(angle), -cos(angle))) * normalStrength;
    float direct = nativeHighlightStrip(depth, height, curvature, aa);
    float diffuse = nativeHighlightStrip(depth, height * 8.0, 1.0, aa);
    float spread = cos(1.3962634015954636);
    float diffuseSpread = cos(1.3962634015954636 * 0.65);
    float key = direct * nativeHighlightAngular(alignment, spread);
    float fill = direct * nativeHighlightAngular(-alignment, spread);
    float diffuseKey = diffuse * nativeHighlightAngular(alignment, diffuseSpread);
    float diffuseFill = diffuse * nativeHighlightAngular(-alignment, diffuseSpread);
    return key + fill + nativeHighlightBias(diffuseKey, 11.333333333333334)
        + nativeHighlightBias(diffuseFill, 11.333333333333334);
}

// render/highlight/NativeVibrantColorMatrix.kt and PressHighlightRenderer.kt
float4 nativeVibrantColorMatrixApply(float4 mask, float4 sampledBackdrop,
    float4 row0, float4 row1, float4 row2, float4 row3, float4 bias, float2 clampParameters) {
    float4 inputColor = float4(sampledBackdrop.rgb / max(sampledBackdrop.a, 0.000001), sampledBackdrop.a);
    float4 transformed = float4(dot(row0, inputColor), dot(row1, inputColor),
        dot(row2, inputColor), dot(row3, inputColor)) + bias;
    float matrixAlpha = clamp(transformed.a, 0.0, 1.0);
    float4 result = float4(transformed.rgb * matrixAlpha, matrixAlpha) * mask.a;
    if (clampParameters.x > 0.0) {
        float3 straight = result.rgb / max(result.a, 0.000001);
        if (clampParameters.y > 0.0) {
            float maximum = max(max(straight.r, straight.g), straight.b);
            if (maximum > clampParameters.x) straight *= clampParameters.x / maximum;
        } else {
            straight = clamp(straight, float3(-0.75), float3(clampParameters.x));
        }
        result.rgb = straight * result.a;
    }
    return result;
}
float4 nativeVibrantColorMatrixApplyOver(float4 mask, float4 sampledBackdrop, float4 destination,
    float4 row0, float4 row1, float4 row2, float4 row3, float4 bias, float2 clampParameters) {
    float4 source = nativeVibrantColorMatrixApply(mask, sampledBackdrop,
        row0, row1, row2, row3, bias, clampParameters);
    return source + destination * (1.0 - source.a);
}
half4 nativeApplyPressGlow(half4 target, float bigOpacity, float littleOpacity, float gain) {
    float4 result = float4(target);
    result = nativeVibrantColorMatrixApplyOver(float4(0.0, 0.0, 0.0, bigOpacity), result, result,
        float4(1.1575000286, -0.1430999935, -0.0143999998, 0.0),
        float4(-0.0425000004, 1.0569999218, -0.0144999996, 0.0),
        float4(-0.0425999984, -0.1429999918, 1.1855999231, 0.0),
        float4(0.0, 0.0, 0.0, 1.0), float4(.0499999970, .0499999970, .0499999970, 0.0), float2(0.0, 0.0));
    result = nativeVibrantColorMatrixApplyOver(float4(0.0, 0.0, 0.0, littleOpacity), result, result,
        float4(float3(1.3937, -0.3577, -0.0360) * gain, 0.0),
        float4(float3(-0.1063, 1.1424, -0.0361) * gain, 0.0),
        float4(float3(-0.1064, -0.3575, 1.4639) * gain, 0.0),
        float4(0.0, 0.0, 0.0, 1.0), float4(0.0), float2(0.0, 0.0));
    return half4(result);
}
float nativePressShadow(float2 p, float2 pressCenter, float2 pressRadius) {
    float normalizedDistance = length((p - pressCenter) / max(pressRadius, float2(0.0001)));
    float x = min(normalizedDistance, 5.0);
    float z = x * x;
    // Collect the original eight-point Gauss-Legendre quadrature's fixed degree-eight
    // Bessel expansion into powers of x squared, preserving its nodes and truncation.
    float integral = 3.32834397e-16;
    integral = integral * z + 9.64113704e-14;
    integral = integral * z + 2.17530282e-11;
    integral = integral * z + 3.68878572e-9;
    integral = integral * z + 4.48217776e-7;
    integral = integral * z + 0.0000364921361;
    integral = integral * z + 0.00179845968;
    integral = integral * z + 0.0451020040;
    integral = integral * z + 0.393469334;
    return clamp(exp(-0.5 * z) * integral, 0.0, 1.0);
}

float4 clearHighlight(float4 target, float mask) {
    return nativeVibrantColorMatrixApplyOver(float4(0.0, 0.0, 0.0, mask), target, target,
        float4(1.3191999197, -.0477999970, -.0046999999, 0.0),
        float4(-.0142000001, 1.2855999470, -.0047999998, 0.0),
        float4(-.0142000001, -.0475999974, 1.3284999132, 0.0),
        float4(0.0, 0.0, 0.0, 1.0), float4(float3(.1999999881), 0.0), float2(1.2, 0.0));
}

half4 main(float2 p) {
    float dp = max(density, .0001);
    float2 v = p - float2(radius);
    float len = length(v);
    float2 normal = len > .0001 ? v / len : float2(0.0, -1.0);
    // Keep the half-point exterior contour inside the key's drawable bounds.
    float extent = max(radius - .5333333333 * dp, 1.0);
    // Frost uses the same disk as the Canvas rim. Keep directional
    // highlights inside the disk, never use their opacity as its silhouette.
    if (frost > .5) extent = radius;
    float sd = len - extent;
    float3 field = float3(sd, normal);
    float coverage = nativeGlassShapeCoverage(field, 1.0);
    float stroke = nativeGlassStrokeKeyFill(field, dp, 1.0, cos(1.3089969389957472));
    if (frost > .5) {
        // Canvas owns the antialiased boundary. Fill its fringe too.
        coverage = 1.0;
        stroke = 0.0;
    }
    if (coverage <= 0.0 && stroke <= 0.0) return half4(0.0);

    // NavigationGlassGeometry.Clear, in points converted to device pixels.
    float lip = mix(18.0 * dp, min(16.0 * dp, .46 * extent), frost);
    float bend = mix(32.5 * dp, min(22.0 * dp, .67 * extent), frost);
    float shift = nativeGlassDisplacement(sd, 1.0 / lip, -bend);
    // Expand the optical footprint along with the spring. Keep the
    // center aligned and pull detail inward most strongly at the rim.
    float contact = smoothstep(0.0, 1.0, frost > .5 ? expansion : press);
    float edgeWeight = smoothstep(.40, 1.0, len / extent);
    float2 ray = p + normal * shift * (1.0 + .12 * contact)
        - v * ((.065 + .095 * contact) * (1.0 - edgeWeight));
    if (frost > .5) {
        // Keep the radial sampling continuous. A folded ray repeats strips
        // of wallpaper around the perimeter of the small fingerprint keys.
        float t = clamp(len / extent, 0.0, 1.0);
        // A broad clear center and a narrow, curved shoulder. Preserve
        // radial ordering and bring more of the outer wallpaper into view.
        float t2 = t*t;
        float t4 = t2*t2;
        float magnification = 1.16 + .19 * contact;
        float shoulder = .57 + .13 * contact;
        ray = float2(radius) + v * (magnification - shoulder*t2 + (.20 + .04 * contact)*t4);
    }
    float opacity = nativeAtlasBlurOpacity(sd + shift, dp, float3(-extent / dp, 1.0, .5));
    // A soft edge during compression, with the digit drawn separately.
    opacity *= 1.0 + contact * (.20 + .58 * edgeWeight);
    // Diffuse the resting center, leaving the rim and the expanded
    // wallpaper detail clear. Reuse the same five taps at all radii.
    float softRadius = min(mix(.43, .13, edgeWeight) * dp, .015 * extent)
        * (1.0 - .78 * contact);
    float blur = mix(.75 * dp * opacity, softRadius, frost);
    float3 sampled = float3(glassBlur(ray, blur).rgb);
    if (frost > .5) {
        float t = clamp(len / extent, 0.0, 1.0);
        // Keep white legends readable without a separate dark center disk.
        // Use the filtered texture directly, avoiding the Clear press matrix.
        // As the face expands, sweep the reflected ray outward and align
        // it radially. The reflection recedes before the color pulse.
        float3 nearColor = clamp(sampled, 0.0, 1.0);
        float2 reflectedRay = mix(float2(v.x * .91 + v.y * .38, v.y * .91 - v.x * .38),
            v * 1.13, contact);
        float3 reflected = float3(content.eval(float2(radius) + reflectedRay).rgb);
        float3 rgb = mix(nearColor, max(nearColor, reflected),
            (.08 + .36 * contact) * smoothstep(.34, .84, t));
        float lum = dot(rgb, float3(.2126, .7152, .0722));
        // Use the wallpaper hue rather than a fixed accent. Keep a shoulder
        // for bright, neutral images so the native white digits stay legible.
        float pulse = clamp(press, 0.0, 1.0);
        float chroma = max(rgb.r, max(rgb.g,rgb.b)) - min(rgb.r, min(rgb.g,rgb.b));
        float saturation = smoothstep(.015,.16,chroma);
        float tone = .114 + .300 * (1.0 - pow(max(1.0 - lum,0.0), 2.48));
        float gain = 1.0 - exp(-5.4 * lum);
        float energy = gain * (1.0 - smoothstep(.46, .97, lum));
        tone += pulse * (.042 * (1.0-lum) + energy * (.33 + .29*saturation));
        float3 body = float3(tone) + (rgb - lum) * (1.16 + pulse * (1.13 + .93 * energy));
        float sky = clamp(.5 + .5 * dot(normal, float2(-.42, -.9075)), 0.0, 1.0);
        float3 pearl = float3(.96, .985, 1.0);
        float3 edge = mix(rgb, pearl, .074 + .06 * sky * sky);
        float3 color = mix(body, edge, smoothstep(.77, 1.0, t) * (1.0 - .68*pulse));
        float band = (t - (.978 - .011 * contact)) / (.026 + .008 * contact);
        float light = smoothstep(.76,.88,t) * exp(-band * band) *
            (.15 + .07 * contact) * sky * sky * sky;
        color = mix(color, pearl, light + (.12 + .16 * sky) * smoothstep(.943, 1.0, t));
        return half4(clamp(color, 0.0, 1.0), 1.0);
    }
    float3 face = clearFace(sampled);
    // Lift the darkest photos before applying the press and contrast curve.
    float shadow = 1.0-smoothstep(.0,.24,dot(sampled,float3(.2126,.7152,.0722)));
    face += shadow * float3(.108,.121,.142);
    // A broad, asymmetric lower caustic travels with the press.
    float depthBand = (len/extent-(.81-.055*contact))/.095;
    float arc = exp(-depthBand*depthBand)*smoothstep(.18,.99,normal.y-.28*normal.x);
    face = mix(face,float3(.87,.95,1.),arc*(.18+.14*contact));
    float4 completed = float4(face, 1.0);
    if (coverage < 1.0 || stroke > 0.0) {
        float3 original = float3(content.eval(p).rgb);
        completed = nativeGlassBackgroundCompletion(completed * coverage, original,
            clearFace(original), stroke, 1.0, -.3);
    }
    if (frost <= .5 && -sd < 8.0 * dp + 1.0) {
        float mask = nativeCasdfHighlightCoverage(sd, normal, dp, 0.0, .75, 1.0);
        if (mask > 0.0) {
            float4 bright = clearHighlight(float4(completed.rgb / max(completed.a, .0001), 1.0), mask);
            completed.rgb = bright.rgb * completed.a;
        }
    }
    float alpha = clamp(completed.a, 0.0, 1.0);
    float3 color = completed.rgb / max(alpha, .0001);
    if (press > 0.0) {
        float glow = nativePressShadow(v, float2(0.0), float2(min(1.5 * radius, 80.0 * dp)));
        // Keep texture contrast even when the press matrix saturates.
        float3 lit = float3(nativeApplyPressGlow(half4(color, 1.0), press, press * glow, 1.0 / .3).rgb);
        color = mix(color, clamp(lit, 0.0, 1.0), .62);
    }
    // Compress only the legend area. Preserve refraction and highlights at the lip.
    float3 rgb = clamp(sampled, 0.0, 1.0);
    float luma = dot(rgb, float3(.2126, .7152, .0722));
    float tone = .275 + .145 * sqrt(luma) + .035 * contact;
    float3 core = float3(tone) + .63 * (rgb - luma);
    float lipMix = smoothstep(.65, .96, len / extent);
    color = mix(core, color, lipMix);
    return half4(clamp(color, 0.0, 1.0) * alpha, alpha);
}
"""
}
