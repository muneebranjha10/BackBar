package com.backbar.crystal.xposed.glass

import android.graphics.RuntimeShader

/** Shared optical pass. Hosts supply a premultiplied silhouette, a soft
 * coverage field and a backdrop sampler in the same local pixel space. */
internal object LiquidGlassEngine {
    fun bind(shader: RuntimeShader, field: ClockMask, width: Float, bend: Float,
             reflection: Float, rim: Float, tint: Float) {
        shader.setInputShader("mask", field.shader)
        shader.setFloatUniform("maskOrigin", field.originX / field.scale, field.originY / field.scale)
        shader.setFloatUniform("maskScale", field.scale)
        shader.setFloatUniform("maskRange", field.range / field.scale)
        shader.setFloatUniform("edge", width.coerceAtLeast(1f))
        shader.setFloatUniform("refraction", bend)
        shader.setFloatUniform("reflection", reflection)
        shader.setFloatUniform("rim", rim)
        shader.setFloatUniform("tint", tint.coerceIn(0f, 1f))
    }

    // Append to a host that defines clock and backdrop(float2).
    const val PASS = """
        uniform shader mask;
        uniform float2 maskOrigin;
        uniform float maskScale;
        uniform float maskRange;
        uniform float edge;
        uniform float refraction;
        uniform float reflection;
        uniform float rim;
        uniform float tint;

        float coverage(float2 uv) { return mask.eval(uv).a; }

        float3 finishGlass(float3 light, float3 ink) {
            // Keep pale clock faces visible on snow or a white wallpaper.
            float glare = smoothstep(0.72, 0.98, dot(light, float3(0.213, 0.715, 0.072)));
            return mix(light, ink, tint) * (1.0 - 0.40 * glare);
        }

        half4 main(float2 p) {
            half4 source = clock.eval(p);
            if (source.a <= 0.001) return half4(0.0);
            float2 uv = (p - maskOrigin) * maskScale;
            float depth = (2.0 * coverage(uv) - 1.0) * maskRange;
            float width = max(1.0, min(edge, maskRange));
            float lip = 1.0 - smoothstep(0.0, width, depth);
            float3 ink = float3(source.rgb) / float(source.a);
            float3 rgb;
            if (lip < 0.001) {
                rgb = finishGlass(float3(backdrop(p)), ink);
            } else {
                // Derivatives in mask texels keep the bevel stable across densities.
                float2 dx = float2(1.0, 0.0);
                float2 slope = float2(coverage(uv - dx) - coverage(uv + dx),
                    coverage(uv - dx.yx) - coverage(uv + dx.yx));
                float magnitude = length(slope);
                float2 outward = slope / max(0.0001, magnitude);
                float tilt = lip * smoothstep(0.015, 0.16, magnitude);
                float2 ray = outward * (refraction * tilt * (0.28 + 0.72 * tilt));
                float3 transmitted = float3(backdrop(p - ray));
                if (dot(ray, ray) > 0.25) {
                    transmitted.r = float(backdrop(p - 1.055 * ray).r);
                    transmitted.b = float(backdrop(p - 0.945 * ray).b);
                }
                rgb = finishGlass(transmitted, ink);
                float facing = dot(outward, float2(-0.6, -0.8));
                float glint = max(0.0, 1.0 - abs(tilt - 0.68) * 2.9);
                float highlight = glint * glint * reflection * max(0.0, facing);
                float contour = tilt * tilt * rim;
                rgb *= 1.0 - clamp(0.24 * contour * max(0.0, -facing), 0.0, 0.42);
                rgb += (1.0 - rgb) * (0.62 * highlight +
                    contour * (0.14 + 0.53 * facing * facing));
            }
            return half4(half3(clamp(rgb, 0.0, 1.0)) * source.a, source.a);
        }
    """
}
