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

    private const val SOURCE = """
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
        uniform float crystal;
        uniform float4 dim;
        uniform float masterTint;
        uniform float join;
        uniform float2 joinOrigin;
        uniform float2 joinSize;
        uniform float4 joinRadii;
        uniform float2 lightDir;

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

        half4 main(float2 coord) {
            float2 e = float2(1.0, 0.0);
            float d = shape(coord);
            float2 normal = float2(
                shape(coord + e.xy) - shape(coord - e.xy),
                shape(coord + e.yx) - shape(coord - e.yx)
            );
            normal = normal / max(length(normal), 0.0001);

            float band = clamp(1.0 + d / max(edge, 1.0), 0.0, 1.0);
            float bend = band * band * band;
            if (crystal > 0.5) bend = band * band;
            float2 offset = -normal * refraction * bend;
            // Appndroid Store 2.1.0 (IQ200Y, GPL-3.0) optical-lens concept,
            // adapted to this renderer's local coordinates and rounded shapes.
            // A small convex core complements the existing edge-only lens.
            // Avoid shifting joined shapes or overlay-only surfaces.
            if (crystal > 0.5 && join < 0.5 && overlay < 0.5) {
                float2 radial = coord - origin - size * 0.5;
                float2 halfSize = max(size * 0.5, float2(1.0));
                float2 normalized = radial / halfSize;
                float core = clamp(1.0 - dot(normalized, normalized), 0.0, 1.0);
                float2 coreOffset = -radial * core * 0.10;
                float limit = min(refraction * 0.25, 3.0);
                coreOffset *= min(1.0, max(limit, 0.0) / max(length(coreOffset), 0.0001));
                offset += coreOffset * (1.0 - band);
            }
            float rimBand = smoothstep(-rimWidth, 0.0, d);
            float light = clamp(dot(normal, lightDir), 0.0, 1.0);
            float shade = clamp(dot(normal, normalize(float2(0.5, 0.85))), 0.0, 1.0);

            if (overlay > 0.5) {
                half highlight = half(clamp(rim * rimBand * (0.18 + 0.5 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
                half darken = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));
                half4 base = half4(highlight, highlight, highlight, clamp(highlight + darken, 0.0, 1.0));
                half amount = half(masterTint);
                return half4(mix(base.rgb, half3(dim.rgb), amount), mix(base.a, half(1.0), amount));
            }

            half4 color = image.eval(coord + offset);
            if (crystal < 0.5 || bend > 0.001) {
                color.r = image.eval(coord + offset * (1.0 + dispersion)).r;
                color.b = image.eval(coord + offset * (1.0 - dispersion)).b;
            }
            half luma = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
            color.rgb = clamp(mix(half3(luma), color.rgb, half(saturation)), 0.0, 1.0);
            color.rgb = mix(color.rgb, half3(dim.rgb), half(dim.a));

            half lit = half(clamp(rim * rimBand * (0.18 + 0.5 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
            half dark = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));
            // Preserve edge readability on white and black backdrops without
            // temporal sampling or an additional texture read.
            if (crystal > 0.5) {
                float luminance = clamp(float(luma) / max(float(color.a), 0.01), 0.0, 1.0);
                float bright = smoothstep(0.55, 0.95, luminance);
                lit *= half(1.0 - 0.35 * bright);
                dark = max(dark, half(clamp(rim * rimBand * bright * 0.075, 0.0, 0.12)));
            }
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

    fun create(): RuntimeShader = RuntimeShader(SOURCE)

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
        shader.setFloatUniform("crystal", if (style.crystal) 1f else 0f)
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
