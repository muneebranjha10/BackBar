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
    float horizon = .018 + .047*sin(3.1*x+time*2.7)*wave;
    float sky = 1. - smoothstep(-.18,.49,y-horizon);
    float belly = smoothstep(.20,1.,y);
    float a = mix(.089+.20*belly,.996,sky);
    float3 ink = mix(float3(.72,.79,1.)*(.105+.185*belly),float3(.004,.004,.011),sky);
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
    float shine = wave * (.40*halo+.115*polish) * smoothstep(-.5,.9,y);
    shine += rim*light*(.52+.28*wave) + (.043-.030*card)*halo;
    shine += card*.11*exp(-d*19.)*smoothstep(.35,1.,y);
    float3 shineColor = mix(float3(.8,.87,1.),float3(1.),rim);
    ink = mix(ink,shineColor,min(shine,1.));
    a += (1.-a)*min(shine,1.);
    if (wave > .001 && abs(y)<.96) {
        float t = time;
        float gate = max(0.,1.-x*x);
        float energy = smoothstep(.70,1.62,t)*(.77+.23*sin(4.5*t+sin(7.*t)));
        float env = gate*(.045+.22*energy);
        float track = horizon + .40*env*sin(4.2*x-3.6*t);
        float z = y-track;
        float3 deep = mix(float3(.025,.25,1.),float3(.025,.96,1.),.5+.5*sin(5.*x-4.*t));
        float3 fire = mix(float3(1.,.04,.18),float3(1.,.62,.06),.5+.5*cos(4.3*x+3.9*t));
        float3 cool = mix(deep,float3(.67,.14,1.),smoothstep(-.07,.90,sin(3.2*x+t*3.)));
        float3 warm = mix(fire,float3(1.,.05,.48),smoothstep(.05,.87,cos(5.*x-t*2.4)));
        float up = env*(.56+.51*sin(4.0*x-4.1*t));
        float down = env*(.57+.56*cos(4.3*x-3.4*t));
        float fold = .42*env*sin(x*5.2+t*3.4);
        float front = smoothstep(-.40,.48,sin(t*4.6-x*2.6));
        float3 topColor = mix(warm,cool,front);
        float3 baseColor = mix(cool,warm,front);
        float soft = .014+.031*(1.-energy);
        float upper = smoothstep(-up-soft,-up+soft,z)*(1.-smoothstep(fold-.045,fold+.044,z));
        float lower = smoothstep(fold-.042,fold+.042,z)*(1.-smoothstep(down-soft,down+soft,z));
        float3 rgb = topColor*upper + baseColor*lower;
        rgb += (.23+.48*energy)*float3(.80,.89,1.)*lineLight(z-fold,1./(.017+.28*env));
        rgb += (.23*topColor+.11*baseColor)*lineLight(z+up,9.)
              +(.23*baseColor+.09*topColor)*lineLight(z-down,8.);
        float3 calm = float3(.12,.48,1.)*lineLight(z+.029,14.) +
            float3(1.,.25,.085)*lineLight(z-.039,17.) +
            float3(.38,.56,.63)*lineLight(z,50.);
        rgb = mix(calm,rgb,smoothstep(.05,.60,energy));
        rgb *= wave*smoothstep(.01,.75-.65*energy,gate);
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
    float2 offset = float2(pos.x*(-.09-.29*uv.y+.31*uv.x*uv.x),
        size.y*(.11+.48*uv.y+.29*uv.x*uv.x-.21*uv.y*uv.y));
    // The answer has a shallow, clear foot, unlike the deep listening bulb.
    float2 foot = float2(-pos.x*.035,size.y*.10)*smoothstep(.20,1.,uv.y)
        + n*min(size.y*.17,bend*.43);
    float2 ray = p + m * mix(offset+n*bend*.67,foot,card);
    float2 split = n * m * min(2.,bend*.058);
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
