// Glasmio 0.1.7 NativeGlassRefraction.kt, Copyright 2026 NEORUAA, Apache-2.0.
// Adapted for Canvas input, premultiplied color and LiquidBar surface geometry.
package com.backbar.crystal.xposed.glass

import android.graphics.Color
import android.graphics.RuntimeShader
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.prefs.ModulePrefs

object LiquidGlassShader {

    private const val REFRACTION_RATIO = 0.18f
    private const val MAX_EDGE_PX = 40f
    private const val DISPERSION = 0.06f
    private const val SATURATION = 1.15f
    private const val RIM_WIDTH = 2.5f

    private const val PRELUDE = """
        uniform shader image;
        uniform float2 origin;
        uniform float2 size;
        uniform float4 radii;
        uniform float refraction;
        uniform float edge;
        uniform float dispersion;
        uniform float rim;
        uniform float rimWidth;
        uniform float overlay;
        uniform float reflection;
        uniform float shadow;
        uniform float saturation;
        uniform float4 dim;
        uniform float masterTint;
        uniform float join;
        uniform float2 joinOrigin;
        uniform float2 joinSize;
        uniform float4 joinRadii;
        uniform float2 lightDir;
        uniform float frostPx;

        float corner(float2 a, float r) {
            float2 q = r - a;
            float k = max(min(edge * 0.5, r), 1.0);
            float h = clamp(0.5 + 0.5 * (q.y - q.x) / k, 0.0, 1.0);
            float inside = mix(q.x, q.y, h) + k * h * (1.0 - h);
            return length(max(q, 0.0)) + min(inside, 0.0) - r;
        }

        float roundedBox(float2 p, float2 boxSize, float4 corners) {
            float2 far = boxSize - p;
            float d = corner(p, corners.x);
            d = max(d, corner(float2(far.x, p.y), corners.y));
            d = max(d, corner(far, corners.z));
            return max(d, corner(float2(p.x, far.y), corners.w));
        }

        float shape(float2 coord) {
            float d = roundedBox(coord - origin, size, radii);
            if (join > 0.5) d = min(d, roundedBox(coord - joinOrigin, joinSize, joinRadii));
            return d;
        }


float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
}
    """
    private const val BODY = """
        half4 main(float2 coord) {
            float2 e = float2(1.0, 0.0);
            float d = shape(coord);
            float2 normal = float2(
                shape(coord + e.xy) - shape(coord - e.xy),
                shape(coord + e.yx) - shape(coord - e.yx)
            );
            normal = normal / max(length(normal), 0.0001);

            float bend = nativeGlassDisplacement(d, 1.0 / max(edge, 1.0), 1.0);
            float2 offset = -normal * refraction * bend;
            float rimBand = smoothstep(-rimWidth, 0.0, d);
            float incidence = dot(normal, lightDir);
            float light = smoothstep(.08, .98, incidence) + .42 * smoothstep(.55, 1.0, -incidence);
            float shade = clamp(dot(normal, normalize(float2(0.5, 0.85))), 0.0, 1.0);

            if (overlay > 0.5) {
                half highlight = half(clamp(rim * rimBand * (0.10 + 0.52 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
                half darken = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));
                half4 base = half4(highlight, highlight, highlight, clamp(highlight + darken, 0.0, 1.0));
                half amount = half(masterTint);
                return half4(mix(base.rgb, half3(dim.rgb), amount), mix(base.a, half(1.0), amount));
            }

            float2 uv = coord + offset;
            half4 color = image.eval(uv);
            if (frostPx > 0.0) {
                // Keep wallpaper detail on the bevel and soften the text area.
                float2 a = float2(.48, .21) * frostPx * (1.0 - bend);
                float2 b = float2(-a.y, a.x);
                color = color * .28 + .18 * (image.eval(uv+a) + image.eval(uv-a)
                    + image.eval(uv+b) + image.eval(uv-b));
            }
            if (bend > 0.001 && dispersion > 0.0) {
    """
    private const val RGB = """
                color.r = image.eval(coord + offset * (1.0 + dispersion)).r;
                color.b = image.eval(coord + offset * (1.0 - dispersion)).b;
    """
    private const val FINISH = """
            }
            half luma = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
            color.rgb = clamp(mix(half3(luma), color.rgb, half(saturation)), 0.0, 1.0);
            color.rgb = mix(color.rgb, half3(dim.rgb), half(dim.a));

            half lit = half(clamp(rim * rimBand * (0.10 + 0.52 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
            half dark = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));
            color.rgb += half3(lit);
            color.rgb -= half3(dark * color.a);
            color.a = clamp(max(color.a, lit + dark), 0.0, 1.0);
            color.rgb = mix(color.rgb, half3(dim.rgb), half(masterTint));
            color.a = mix(color.a, half(1.0), half(masterTint));
            color.rgb = clamp(color.rgb, 0.0, color.a);
            if (color.a < 0.02) return half4(0.0);
            return color;
        }
    """

    fun create(): RuntimeShader = RuntimeShader(PRELUDE + BODY + RGB + FINISH)

    // Restrict the seven-band sample to the refracting lip of lock cards.
    fun createCard(spectrum: String): RuntimeShader = RuntimeShader(
        PRELUDE + spectrum + BODY + "color = nativeGlassAberrate(uv, offset * dispersion, 0.0);" + FINISH
    )

    fun join(shader: RuntimeShader, join: GlassJoin, offset: Float, scale: Float) {
        val rect = join.rect
        if (rect.isEmpty) return
        val width = rect.width() * scale
        val height = rect.height() * scale
        val radii = join.radii
        val topLeft = radii[0].coerceAtLeast(0f) * scale
        val topRight = radii[2].coerceAtLeast(0f) * scale
        val bottomRight = radii[4].coerceAtLeast(0f) * scale
        val bottomLeft = radii[6].coerceAtLeast(0f) * scale
        val fit = fitScale(width, height, topLeft, topRight, bottomRight, bottomLeft)
        shader.setFloatUniform("join", 1f)
        shader.setFloatUniform("joinOrigin", offset + rect.left * scale, offset + rect.top * scale)
        shader.setFloatUniform("joinSize", width, height)
        shader.setFloatUniform("joinRadii", topLeft * fit, topRight * fit, bottomRight * fit, bottomLeft * fit)
    }

    fun update(
        shader: RuntimeShader,
        originX: Float,
        originY: Float,
        width: Float,
        height: Float,
        radii: FloatArray,
        tint: Int,
        style: LiquidGlassStyle,
        resolution: Float = 1f,
        lightX: Float = GlassLight.defaultX,
        lightY: Float = GlassLight.defaultY
    ) {
        shader.setFloatUniform("frostPx", 0f)
        shader.setFloatUniform("lightDir", lightX, lightY)
        shader.setFloatUniform("masterTint", GlobalGlassTint.opacity(0f, GlobalGlassTint.fraction(
            ModulePrefs.float(PrefKeys.GLOBAL_GLASS_TINT, 0f))))
        val base = (minOf(width, height) * REFRACTION_RATIO).coerceAtMost(MAX_EDGE_PX * resolution) *
            style.edgeScale.coerceIn(0.15f, 1f)
        shader.setFloatUniform("origin", originX, originY)
        shader.setFloatUniform("size", width, height)
        val topLeft = radii[0].coerceAtLeast(0f)
        val topRight = radii[1].coerceAtLeast(0f)
        val bottomRight = radii[2].coerceAtLeast(0f)
        val bottomLeft = radii[3].coerceAtLeast(0f)
        val fit = fitScale(width, height, topLeft, topRight, bottomRight, bottomLeft)
        shader.setFloatUniform("radii", topLeft * fit, topRight * fit, bottomRight * fit, bottomLeft * fit)
        shader.setFloatUniform("refraction", base * style.refraction * (if (style.crystal) 1.15f else 1f))
        shader.setFloatUniform("edge", base.coerceAtLeast(1f))
        shader.setFloatUniform("dispersion", if (style.crystal) 0.035f else DISPERSION)
        shader.setFloatUniform("rim", style.rim)
        shader.setFloatUniform("overlay", if (style.overlay) 1f else 0f)
        shader.setFloatUniform("rimWidth", ((if (style.crystal) 1.6f else RIM_WIDTH) * resolution * style.rimWidthScale).coerceAtLeast(1f))
        shader.setFloatUniform("reflection", style.reflection)
        shader.setFloatUniform("shadow", style.shadow * (if (style.crystal) 0.35f else 1f))
        shader.setFloatUniform("saturation", if (style.crystal) 1f else SATURATION)
        shader.setFloatUniform("join", 0f)
        shader.setFloatUniform(
            "dim",
            Color.red(tint) / 255f,
            Color.green(tint) / 255f,
            Color.blue(tint) / 255f,
            Color.alpha(tint) / 255f
        )
    }

    private fun fitScale(width: Float, height: Float, topLeft: Float, topRight: Float, bottomRight: Float, bottomLeft: Float): Float {
        var scale = 1f
        scale = minOf(scale, sideScale(width, topLeft + topRight))
        scale = minOf(scale, sideScale(height, topRight + bottomRight))
        scale = minOf(scale, sideScale(width, bottomRight + bottomLeft))
        scale = minOf(scale, sideScale(height, bottomLeft + topLeft))
        return scale
    }

    private fun sideScale(side: Float, sum: Float): Float = if (sum > side && sum > 0f) side / sum else 1f
}
