package com.backbar.crystal.ui.components

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import com.backbar.crystal.ui.theme.LocalPalette

@Composable
fun MeshBackground(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    if (palette.isDark) {
        Canvas(modifier) { drawRect(androidx.compose.ui.graphics.Color.Black) }
        return
    }
    val colors = palette.mesh
    val strength = LIGHT_STRENGTH
    val shader = remember { runCatching { RuntimeShader(GLOW_SHADER) }.getOrNull() }
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        if (shader == null || size.minDimension <= 0f) { drawRect(colors.first()); return@Canvas }
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("strength", strength)
        colors.forEachIndexed { index, color ->
            shader.setFloatUniform("c$index", color.red, color.green, color.blue, 1f)
        }
        drawRect(ShaderBrush(shader))
    }
}

private const val LIGHT_STRENGTH = 0.9f

private const val GLOW_SHADER = """
uniform float2 size;
uniform float strength;
uniform float4 c0;
uniform float4 c1;
uniform float4 c2;
uniform float4 c3;

float glow(float2 p, float2 center, float radius) {
    float d = distance(p, center) / radius;
    return exp(-d * d);
}

half4 main(float2 coord) {
    float2 p = coord / size.x;
    float h = size.y / size.x;
    float3 color = c0.rgb;
    color = mix(color, c1.rgb, glow(p, float2(0.08, 0.1), 0.8) * strength);
    color = mix(color, c2.rgb, glow(p, float2(1.0, h * 0.58), 0.85) * strength * 0.8);
    color = mix(color, c3.rgb, glow(p, float2(0.25, h * 1.05), 0.75) * strength * 0.7);
    float bandDistance = (p.x + p.y * 0.30 - 0.86) * 3.8;
    float band = exp(-bandDistance * bandDistance);
    color += float3(0.010, 0.016, 0.030) * band * strength;
    return half4(color, 1.0);
}"""
