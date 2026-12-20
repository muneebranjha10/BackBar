package com.backbar.crystal.assistant

/** Display-space edge lighting. The shader needs no image or capture of the foreground app.
 * Keep the ribbon and travelling wave in one pass so they share the exact same contour. */
internal const val EDGE_LIGHT = """
uniform float2 size;
uniform float time;
uniform float warm;
uniform float keyY;
uniform float radius;

float ease(float a,float b,float z) { float k=clamp((z-a)/(b-a),0.0,1.0); return k*k*(3.0-2.0*k); }
float gaussian(float a) { return exp2(-1.4427*a*a); }
half4 main(float2 p) {
    float2 uv = p/size;
    float w = min(size.x,size.y);
    float t = time;
    float key = (uv.y-keyY)*size.y/w;
    float press = ease(0.0,0.07,t)*(1.0-ease(0.38,0.78,t));
    float dent = (1.0-ease(0.085,0.19,abs(key)))*press;
    float2 pos = p;
    pos.x += w*0.012*dent*ease(0.86,1.0,uv.x);
    float2 q = abs(pos-size*0.5)-size*0.5+float2(radius);
    float inside = radius-length(max(q,float2(0.0)))-min(0.0,max(q.x,q.y));
    float d = max(0.0,inside)/w;
    float fade = ease(0.0,0.065,t)*(1.0-ease(2.19,2.45,t));
    // Bound the expensive light calculation to a band around the edge.
    // The center stays clear when the assistant opens underneath.
    if (inside < -1.0 || fade <= 0.0 || d >= .145) return half4(0.0);

    // The short cool take and slower amber take in the reference.
    float flight = mix(0.285,0.675,warm);
    float phase = max(0.0,(t-0.15)/flight);
    float front = phase*(1.73-0.73*min(phase,1.0));
    float r = length(float2((1.0-uv.x)*0.68,(uv.y-keyY)*1.03));
    float lit = ease(r-0.045,r+0.072,front);
    float seed = (1.0-ease(0.09,0.235,abs(key)))*ease(0.94,1.0,uv.x);
    float reach = max(seed,lit);
    float peak = ease(0.13,0.13+flight*0.4,t);
    float settle = max(0.0,t-0.15-flight*0.75);
    float pulse = peak*exp2(-settle*mix(5.5,2.9,warm));
    float shock = gaussian((r-front)*9.0)*peak*(1.0-ease(0.78,1.17,phase));
    float flow = 0.055*sin(3.9*t+uv.x*3.1)+0.029*sin(t*5.2+uv.y*8.0);
    float v = uv.y+flow;
    float x = uv.x+0.08*sin(t*3.0+uv.y*3.0);

    float3 rose = float3(1.0,0.055,0.215);
    float3 pink = float3(1.0,0.115,0.805);
    float3 purple = float3(0.525,0.19,1.0);
    float3 ice = float3(0.20,0.49,1.0);
    float3 gold = float3(1.0,0.56,0.045);
    float3 cool = mix(rose,pink,ease(0.15,0.64,v));
    cool = mix(cool,purple,ease(0.55,0.96,v));
    float3 ocean = mix(purple,ice,ease(0.07,0.39,v));
    ocean = mix(ocean,purple,ease(0.42,0.68,v));
    ocean = mix(ocean,ice,ease(0.75,0.96,v));
    cool = mix(cool,ocean,ease(0.33,1.04,x)*ease(0.025,0.24,v));
    float3 violet = mix(pink,float3(0.755,0.015,1.0),ease(0.12,0.83,x));
    float3 amber = mix(gold,violet,ease(0.02,0.48,v));
    amber = mix(amber,gold,ease(0.59,1.01,v));
    float corner = max(ease(0.38,1.03,x)*(1.0-ease(0.0,0.325,v)),
                       (1.0-ease(-0.02,0.42,x))*ease(0.65,1.0,v));
    amber = mix(amber,mix(float3(1.0,0.81,0.94),ice,ease(0.9,1.89,t)),corner);
    float3 hue = mix(cool,amber,warm);
    float energy = 0.5+0.5*sin(6.0*t+uv.x*4.0-uv.y*5.0);
    float line = 0.008+0.002*energy+0.008*pulse;
    float core = gaussian((d-line*0.6)/(line*0.69));
    float2 glow = exp2(-min(p,size-p)/w/(0.011+0.05*pulse+0.025*shock));
    float halo = glow.x+glow.y-glow.x*glow.y;
    // Blend all four edges for the broad light so there is no diagonal seam.
    float2 farEdge = min(p,size-p)/w;
    float2 bloom = exp2(-farEdge/(0.084+0.48*pulse));
    float haze = bloom.x+bloom.y-bloom.x*bloom.y;
    float burst = gaussian((1.0-uv.x)*2.65)*gaussian(key*1.8)*pulse;
    float hot = pulse*gaussian((1.0-uv.x)*4.0)*gaussian(key*2.7);
    float a = reach*(core*0.87+halo*0.49+haze*(0.07+0.75*pulse)+0.31*burst)+shock*0.27;
    float3 color = hue*(1.0+0.35*halo+0.22*shock);
    color += float3(0.85,0.89,1.0)*(core*(0.18+0.16*energy+0.44*pulse)+0.57*hot+0.20*shock+0.26*burst);
    float start = ease(0.135,0.26,t);
    a = mix(0.72*seed*gaussian((d-0.003)/0.0035),a,start);
    a = min(.91,a)*fade*ease(-1.0,0.75,inside)*(1.-ease(.072,.145,d));
    return half4(clamp(color,0.0,1.0)*a,a);
}
"""
