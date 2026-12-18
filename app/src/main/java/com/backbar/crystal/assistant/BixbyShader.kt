/*
 * Refraction adapted from Glasmio 0.1.7 NativeGlassRefraction.kt
 * Copyright 2026 NEORUAA, Apache-2.0. See assets/licenses/glasmio-notice.txt.
 * Adapted to a rounded capsule with vertical compression and spectral sampling.
 */
package com.backbar.crystal.assistant

internal object BixbyShader {
    // All light is premultiplied. The bottom transmits the actual scene.
    const val SHELL = """
uniform float2 center;
uniform float2 size;
uniform float radius;
uniform float wave;
uniform float card;
uniform float time;

float lineLight(float d, float k) { return exp(-abs(d) * k); }
half4 main(float2 p) {
    float2 pos = p-center;
    float2 q = abs(pos) - size + radius;
    float inside = radius - length(max(q,0.)) - min(max(q.x,q.y),0.);
    if (inside < -1.) return half4(0.);
    float d = max(inside,0.) / size.y;
    float2 uv = pos/size;
    float x = uv.x;
    float y = uv.y;
    float pulse = .5-.5*cos(time*2.35);
    float gate = max(0.,1.-x*x);
    float horizon = .045 + gate*(.09*sin(3.9*time+1.9*x)+.035*sin(6.1*time-3.*x));
    float sky = 1.-smoothstep(-.24,.39,y-horizon);
    float belly = smoothstep(.60,1.,y);
    float a = mix(.042+.075*belly,.997,sky);
    float3 ink = mix(float3(.71,.81,1.)*(.032+.06*belly),float3(.006,.006,.014),sky);
    float folded = .14 + .26*smoothstep(.48,1.,y);
    ink = mix(float3(.019,.019,.027) * (1.-.8*card) + float3(.05,.04,.09)*folded,ink,wave);
    // The reference opens into the scene at the base, with a dark field
    // behind the answer and a narrow violet reflection on the glass lip.
    float transmit = smoothstep(.07,.96,y);
    a = mix(.995 - card*.91*transmit,a,wave);
    ink += card*float3(.056,.057,.095)*transmit;
    float halo = exp(-d*10.);
    float polish = exp(-d*3.1);
    float rim = 1.-smoothstep(.4,max(1.7,size.y*.023),inside);
    float light = clamp(.43+.55*y-.28*x,.03,1.);
    float shine = wave * (.29*halo+.068*polish) * smoothstep(-.20,.95,y);
    shine += rim*light*(.52-.26*wave) + (.043-.030*card-.035*wave)*halo;
    shine += card*.11*exp(-d*19.)*smoothstep(.35,1.,y);
    float3 shineColor = mix(float3(.8,.87,1.),float3(1.),rim);
    ink = mix(ink,shineColor,min(shine,1.));
    a += (1.-a)*min(shine,1.);
    if (wave > .001 && abs(y)<.96) {
        // A soft blue/coral caustic at rest. The two spectral folds
        // open only on the crest, then settle back to the narrow line.
        float z = y-horizon;
        float focus = exp(-3.9*x*x);
        float reverse = smoothstep(-.36,.36,sin(time*4.85-.40));
        float side = mix(-z,z,reverse);
        float3 blue = float3(.065,.425,.99);
        float3 coral = float3(1.,.345,.19);
        float width = .075+.05*pulse;
        float3 glow = mix(blue,coral,smoothstep(-.042,.042,side+.025*x));
        glow *= (.31+.59*focus)*exp(-pow(abs(z)/width,1.55));
        glow += float3(.70,.78,.85)*(.25+.75*focus)*lineLight(z,31.);
        glow += float3(.12,.16,.28)*focus*lineLight(z,5.);
        float energy = smoothstep(.54,.96,pulse)*smoothstep(1.95,2.60,time);
        float spread = .24*gate*gate;
        float fold = spread*.58*sin(3.8*x+time*4.8);
        float u = clamp(.5+.70*x+.13*sin(time*4.3),0.,1.);
        float3 cold = mix(float3(.04,.20,1.),float3(.0,.91,1.),smoothstep(.10,.44,u));
        cold = mix(cold,float3(.25,1.,.57),smoothstep(.39,.66,u));
        cold = mix(cold,float3(.46,.20,1.),smoothstep(.65,.94,u));
        float3 warm = mix(float3(1.,.23,.04),float3(1.,.83,.12),smoothstep(.08,.38,u));
        warm = mix(warm,float3(1.,.075,.095),smoothstep(.38,.75,u));
        warm = mix(warm,float3(.63,.14,.95),smoothstep(.74,.97,u));
        float3 band = mix(cold,warm,smoothstep(-.04,.04,side-fold));
        band *= 1.-smoothstep(spread-.032,spread+.035,abs(z));
        band += float3(.72,.80,.85)*lineLight(side-fold,22.)*gate;
        float3 rgb = mix(glow,band+.26*glow,energy);
        rgb *= wave*smoothstep(.03,.78-.57*energy,gate);
        ink += rgb;
        a = max(a,max(rgb.r,max(rgb.g,rgb.b)));
    }
    a = min(1.,a);
    return half4(clamp(ink,0.,a),a)*smoothstep(-.8,.8,inside);
}
"""
    // Bound exclusively to the launcher's own content, never a screen capture.
    const val LENS = """
uniform shader content;
uniform float2 center;
uniform float2 size;
uniform float radius;
uniform float power;
uniform float card;

float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
}
float2 nativeGlassDisplacementNormal(float2 gradient, float4 displacementMatrix) {
    return float2(dot(gradient, displacementMatrix.xy), dot(gradient, displacementMatrix.zw));
}
float nativeGlassRefractionWeight(float signedDistance, float threshold0, float threshold1, float opacity) {
    float width = threshold1 - threshold0;
    float progress = width != 0.0 ? clamp((signedDistance - threshold0) / width, 0.0, 1.0)
        : step(threshold1, signedDistance);
    return opacity * progress;
}
float2 nativeGlassAberrationNormal(float2 gradient, float4 matrix, float2 direction) {
    return float2(
        dot(float2(dot(matrix.zw, direction), direction.x * matrix.w - direction.y * matrix.z), gradient),
        dot(float2(dot(matrix.xy, direction), direction.x * matrix.y - direction.y * matrix.x), gradient)
    );
}

half4 nativeGlassSample(float2 coordinate, float filterRadius) {
    return content.eval(coordinate);
}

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
    // Literal premultiplied-mode shuffle in aberrate_texture's AIR. Opaque sources keep alpha 1.
    return half4(result.r * alpha, result.g * alpha, result.b, alpha * alpha);
}

half4 main(float2 p) {
    float2 pos = p - center;
    float2 b = abs(pos) - size + radius;
    float d = length(max(b,0.)) + min(max(b.x,b.y),0.) - radius;
    if (d>=0.) return content.eval(p);
    float2 uv = pos/size;
    float2 n = sign(pos)*max(b,0.);
    n /= max(1.,length(n));
    float bend = nativeGlassDisplacement(d,1.0/size.y,size.y*.56);
    float m = power * smoothstep(0.,2.,-d);
    // Compress the scene into the clear lower bowl. The ray fans out
    // towards the corners, pulling more of each widget under the rim.
    float v = max(uv.y,0.);
    float bowl = smoothstep(-.22,.55,uv.y);
    float2 offset = float2(pos.x*(.10+.26*v+.34*uv.x*uv.x),
        size.y*(-.06+.62*v+.52*v*v+.41*uv.x*uv.x));
    offset *= bowl;
    float2 normal = nativeGlassDisplacementNormal(n,float4(.82,0.,0.,1.16));
    // The answer has a shallow, clear foot, unlike the deep listening bulb.
    float2 foot = float2(-pos.x*.035,size.y*.10)*smoothstep(.20,1.,uv.y)
        + n*min(size.y*.17,bend*.43);
    float2 ray = p + m * mix(offset+normal*bend*bowl,foot,card);
    float2 split = n * m * min(2.,bend*.058);
    if (card < .001) {
        float fringe = nativeGlassRefractionWeight(d,-size.y*.48,0.,m);
        if (fringe < .01) return content.eval(ray);
        half4 spectral = nativeGlassAberrate(ray,normal*fringe*min(3.,size.y*.019),0.);
        return min(spectral,half4(spectral.a));
    }
    half4 s = content.eval(ray);
    half4 c = half4(content.eval(ray+split).r,s.g,content.eval(ray-split).b,s.a);
    float softness = card * smoothstep(.08,.49,uv.y) * (1.-smoothstep(.50,.86,uv.y));
    if (softness > .001) {
        float2 delta = float2(size.x*.008,0.);
        half4 blur = (content.eval(ray+delta) + content.eval(ray-delta)
            + content.eval(ray+delta.yx) + content.eval(ray-delta.yx))*.25;
        c = mix(c,blur,half(softness*.75));
    }
    return min(c,half4(c.a));
}
"""
}
