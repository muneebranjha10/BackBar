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
float3 spectrum(float x, float t) {
    float a = .5 + .5 * sin(x*4.8 + t);
    float b = .5 + .5 * sin(x*7.3 - t*.91);
    float3 blue = mix(float3(.14,.31,1.),float3(.08,.94,1.),b);
    float3 red = mix(float3(1.,.04,.28),float3(1.,.63,.18),b);
    return mix(blue,red,smoothstep(.22,.82,a));
}
half4 main(float2 p) {
    float2 pos = p-center;
    float2 q = abs(pos) - size + radius;
    float inside = radius - length(max(q,0.)) - min(max(q.x,q.y),0.);
    if (inside < -1.) return half4(0.);
    float d = max(inside,0.) / size.y;
    float2 uv = pos/size;
    float x = uv.x;
    float y = uv.y;
    float horizon = .018 + .047*sin(3.1*x+time*2.7)*wave;
    float sky = 1. - smoothstep(-.18,.49,y-horizon);
    float belly = smoothstep(.20,1.,y);
    float a = mix(.089+.20*belly,.996,sky);
    float3 ink = mix(float3(.72,.79,1.)*(.105+.185*belly),float3(.004,.004,.011),sky);
    float folded = .14 + .26*smoothstep(.48,1.,y);
    ink = mix(float3(.019,.019,.027) * (1.-.8*card) + float3(.05,.04,.09)*folded,ink,wave);
    a = mix(.995 - card*.72*smoothstep(.06,.88,y),a,wave);
    ink += card*float3(.065,.067,.088)*smoothstep(.10,.99,y);
    float halo = exp(-d*10.);
    float polish = exp(-d*3.1);
    float rim = 1.-smoothstep(.4,max(1.7,size.y*.023),inside);
    float light = clamp(.43+.55*y-.28*x,.03,1.);
    float shine = wave * (.27*halo+.072*polish) * smoothstep(-.5,.9,y);
    shine += rim*light*(.53+.26*wave) + .043*halo;
    float3 shineColor = mix(float3(.8,.87,1.),float3(1.),rim);
    ink = mix(ink,shineColor,min(shine,1.));
    a += (1.-a)*min(shine,1.);
    if (wave > .001 && abs(y)<.96) {
        float t = time;
        float gate = max(0.,1.-x*x);
        float energy = .1 + .90*smoothstep(.74,1.66,t)*(.64+.36*sin(4.5*t+sin(7.*t)));
        float env = gate*(.037+.24*energy);
        float track = horizon + .55*env*sin(4.2*x-3.6*t);
        float3 rgb = float3(0.);
        for (int j=0; j<4; j++) {
            float k = float(j);
            float curve = track + env*(.72*sin(6.6*x + k*1.52 + t*(1.9+.43*k)) +
                .53*sin(3.9*x - t*3.4 + k));
            float delta = y - curve;
            float3 dye = spectrum(x+.29*k,t*2.3+.91*k);
            float strip = lineLight(delta,118.-energy*56.);
            float fold = lineLight(delta,.96/(.017+env*.27));
            float glow = lineLight(delta,10.);
            rgb += (.52*strip+.34*fold+.16*glow)*dye;
        }
        rgb += float3(.13,.21,.38)*lineLight(y-track,6.);
        rgb += float3(.56,.68,.89)*lineLight(y-track,82.)*(1.-.7*energy);
        rgb *= wave*smoothstep(.01,.56,gate);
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
float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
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
    float2 ray = p + m * (float2(-pos.x*.23,size.y*(.18+.48*uv.y)) - n*bend);
    float2 split = n * m * min(2.,bend*.058);
    half4 s = content.eval(ray);
    half4 c = half4(content.eval(ray+split).r,s.g,content.eval(ray-split).b,s.a);
    return min(c,half4(s.a));
}
"""
}
