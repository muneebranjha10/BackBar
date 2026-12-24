/*
 * Refraction adapted from Glasmio 0.1.7 NativeGlassRefraction.kt
 * Copyright 2026 NEORUAA, Apache-2.0. See assets/licenses/glasmio-notice.txt.
 * Adapted to a deformable superellipsoid and spectral sampling.
 */
package com.backbar.crystal.assistant

internal object BixbyShader {
    private const val PROFILE = """
uniform float2 center;
uniform float2 size;
uniform float radius;
uniform float wave;
uniform float card;
uniform float time;
uniform float releaseT;
uniform float unit;
uniform float originY;

float ga(float x) { return exp(-x*x); }
float sq(float x) { return x*x; }
float sat(float x) { return clamp(x,0.,1.); }
float3 addlight(float3 c, float3 g) { return c+(1.-c)*g; }
float depthAt(float t,float c) {
    return smoothstep(.045,.309,t)*(1.-smoothstep(.13,.432,c));
}
float dentAt(float t,float c) {
    float dt = max(0.,t-.306);
    return .082*cos(32.*dt)*exp(-11.8*dt)*smoothstep(.045,.309,t)+.15*ga((c-.258)*17.);
}
float cardDistance(float2 pos) {
    float2 q = abs(pos)-size+radius;
    return radius-length(max(q,0.))-min(max(q.x,q.y),0.);
}
// Signed distance in pixels, surface normal and radial coordinate. Both
// render passes use the same deformation even during the neck contraction.
float4 profile(float2 pos) {
    float2 uv = pos/size;
    float v = uv.y;
    float stretch = smoothstep(.09,.30,time)*(1.-smoothstep(.16,.38,releaseT));
    float exponent = 2.+.35*stretch;
    float pinch = .39*ga((releaseT-.265)/.075)*ga((v+.14)*3.3);
    float ripple = .016*ga((time-.218)*13.2)*sin(5.2*v-24.*time);
    float shape = max(.15,1.+dentAt(time,releaseT)*(.20-v)*smoothstep(-.8,.28,v)+pinch+ripple);
    float2 q = abs(uv)*float2(shape,1.);
    float2 powerXY = pow(q,float2(exponent-1.));
    float len = pow(dot(q,powerXY),1./exponent);
    float2 n = sign(uv)*powerXY;
    n.y -= abs(uv.x*n.x)*21.78*(v+.14)*pinch;
    n.x *= shape;
    float scale = len/max(.0001,length(n/size));
    float sd = (1.-len)*clamp(scale,min(size.x,size.y)*.82,max(size.x,size.y)*1.04);
    n /= max(.00001,length(n));
    float roundness = smoothstep(.015,.245,time);
    return float4(mix(cardDistance(pos),sd,wave*roundness),n,len);
}
"""
    const val SHELL = PROFILE + """
uniform float voice;
uniform float onset;
float4 panel(float d, float y, float x) {
    float folded = .14+.26*smoothstep(.48,1.,y);
    float3 ink = float3(.019,.019,.027)*(1.-.8*card)+float3(.05,.04,.09)*folded;
    // The shallow processing capsule needs a dark centre for its status text.
    // Blend in the deeper search lens as the field grows vertically.
    float fieldDepth = smoothstep(.082,.124,size.y/max(unit,.001)*.001);
    float transmit = mix(smoothstep(mix(-.04,-.32,fieldDepth),.82,y), smoothstep(-.23,1.,y),card);
    // A translucent neutral bed behind the text, clearing towards the foot.
    float a = .998 - (.86+.01*card)*transmit;
    // Keep the text legible while transmitting the launcher through the shoulders.
    a -= (1.-card)*.16*smoothstep(.57,.98,abs(x))*smoothstep(-.68,.04,y)*(1.-transmit);
    // Leave the text bed dark, with a continuous graphite-to-clear foot.
    ink += card*float3(.018,.019,.027)*(1.-transmit);
    float glint = card*ga((y-.90)*16.)*exp(-max(0.,d)*6./size.y);
    ink += float3(.19,.28,.44)*glint;
    ink += float3(.05,.042,.034)*transmit*(1.-card);
    ink += card*float3(.056,.057,.095)*transmit;
    float halo = exp(-max(0.,d)*10./size.y);
    float rim = 1.-smoothstep(.4,clamp(unit*2.7,1.7,4.2),d);
    float shine = rim*clamp(.58+.38*y,.24,1.)*.73 + (.043+.012*card)*halo;
    shine += card*.11*exp(-max(0.,d)*19./size.y)*smoothstep(.35,1.,y);
    // Directional reflection along the shoulder and lower bevel.
    float arc = ga((y-.77+.18*x*x)*12.);
    shine += (1.-card)*(.32*halo+.14*arc)*(.65+.35*cos(4.*x-1.6*y));
    ink = mix(ink,mix(float3(.8,.87,1.),float3(1.),rim),shine);
    // Carry a spectral reflection through processing and into the reply rim.
    // The effect is independent of speech events and stays outside the text bed.
    float phase = 3.2*x + 3.8*time + 1.15*y;
    float3 prism = .52 + .46*cos(phase + float3(0.,2.1,4.2));
    float lip = exp(-max(0.,d)/max(1.,unit*6.));
    float ribbon = ga((y-.67-.085*sin(phase))*6.)*(1.-card);
    ink = addlight(ink,prism*(.105*lip + .035*ribbon));
    a += (1.-a)*shine;
    return float4(ink*a,a);
}
half4 main(float2 p) {
    float2 pos = p-center;
    float2 uv = pos/size;
    if (wave < .0001) {
        float d = cardDistance(pos);
        return half4(panel(d,uv.y,uv.x)*smoothstep(-.8,.8,d));
    }
    float4 surface = profile(pos);
    float sd = surface.x/unit;
    float len = surface.w;
    float edge = smoothstep(-.72,.72,surface.x);
    float u = uv.x;
    float ax = abs(u);
    float v = uv.y;
    float h = size.y/unit;
    float age = time;
    float depth = depthAt(age,releaseT);
    float shine = ga((age-.31)*7.)+ga((releaseT-.255)*8.5);
    float impulse = ga((age-.014)*21.)+ga((releaseT-.396)*27.);
    float ring = 19.+9.*smoothstep(-.08,.14,age)+20.*smoothstep(.26,.485,releaseT);
    float rr = length(float2(pos.x,p.y-originY))/unit;
    float spark = smoothstep(.1,.32,releaseT)*impulse*(.72*ga((rr-ring)*.86)+.50*ga((rr-17.)*.085));
    float fade = (1.-smoothstep(64.,106.,(abs(pos.x)-size.x)/unit))*
        (1.-smoothstep(64.,105.,(pos.y-size.y)/unit));
    float sh = fade*depth*(.17*smoothstep(-96.,0.,sd+10.)+.24*smoothstep(-24.,2.,sd+4.))*smoothstep(-1.,.13,v);
    float3 halo = float3(.72,.89,1.)*spark+float3(.13,.21,.31)*ga((sd+2.)*.08)*shine*smoothstep(-.4,.95,v);
    float4 outside = wave*float4(halo,min(1.,sh+halo.b));
    if (edge < .0001) return half4(outside);
    float pi = 3.14159265;
    float theta = atan(v,u+.000001);
    float speed = sin(5.4*age);
    float bend = 1.-sqrt(sat(1.-len*len));
    float lower = smoothstep(-.38,.37,v);
    float dome = -.16-.14*pow(ax,8.)+.012*speed;
    float cap = 1.-smoothstep(dome-.155,dome+.24,v);
    float openT = smoothstep(.007,.87,depth);
    float pass = openT*mix(.70+.30*smoothstep(-.08,.30,v),.021,cap);
    float3 col = (float3(.0025,.0032,.007)+float3(.016,.017,.024)*sq(bend))*(1.-pass);
    float dim = 1.-.08*ga((len-.94)*26.)*lower;
    float polish = (.036+.092*smoothstep(.64,1.,len)+.13*sq(bend))*lower*openT;
    col = addlight(col*dim,float3(.95,.985,1.)*polish);
    col += float3(.15,.16,.22)*(ga((v+.04)*4.2)*.41*openT);
    float closing = smoothstep(.055,.327,releaseT);
    float throat = ga((releaseT-.265)/.075);
    float beam = (.64+.36*smoothstep(.00,.155,age))*(1.-smoothstep(.06,.36,releaseT));
    float face=.53+.47*sin(theta);
    float under=smoothstep(-.55,.5,v);
    float ramp=smoothstep(-.96,.60,v);
    float bevel=ga(sd/(.061*h+1.))*(.065+.24*face);
    float line=ga((sd-1.)/(.75+.004*h));
    float inner=ga((sd-h*.053)/(1.+.008*h));
    float blink=ga((ax-.87)*11.)*ga((v-.32)*3.2);
    // A traveling caustic. Two glints meet at the base on the release.
    float path=smoothstep(.075,.375,age);
    float arc=atan(v,ax+.0001);
    float departure=smoothstep(.06,.32,releaseT);
    float sweepAngle=-1.52+path*3.09;
    float leading=(1.-smoothstep(.35,.47,age))*smoothstep(.01,.13,age);
    float leaving=smoothstep(.01,.14,releaseT)*(1.-smoothstep(.327,.428,releaseT));
    float stepAngle=mix(sweepAngle,-.12+1.691*departure,leaving);
    float s0=(arc-stepAngle)*4.8;
    float hotEdge=(leading+leaving);
    float fr=ga(s0)*hotEdge;
    float radiance=ga(sd/(.033*h+.15))+.46*ga(sd/(.115*h+.2))+.13*ga(sd/(.27*h+.2));
    float3 fringe=float3(.98,.44,.11)*ga(s0+1.05)+float3(.07,.55,1.)*ga(s0-.97);
    col+=fringe*(radiance*hotEdge*.42)+float3(.77,.91,1.)*(.73*fr*radiance);
    col+=float3(.6,.81,1.)*(ga(s0*2.7)*hotEdge*(.216*ga(sd/(.23*h+.1))));

    float turn=pi*(1.-smoothstep(.020,.58,age))+pi*.43;
    float edgeRun=ga((sin(.5*(theta-turn)))*7.0)*smoothstep(0.,.1,age)*(1.-smoothstep(.42,.71,age));
    float slash=ga((theta-pi*.49+1.12*cos(10.*releaseT))/.20)*smoothstep(.01,.15,releaseT);
    float spec=(.17+.39*ramp+.235*under*face+.22*blink)*line;
    // Soft reflected strip follows the curvature even outside One UI Home.
    spec+=.19*ga((len-.86)*14.)*ga((ax-.42)*2.9)*cap*openT;
    spec+=inner*(.10*under+.22*blink)+bevel*smoothstep(-1.,.16,v);
    spec+=(edgeRun+slash)*(line+.60*ga(sd*.15)+.095*ga(sd*.038));
    col=addlight(col,float3(.95,.985,1.)*sat(spec));
    col+=float3(.054,.072,.090)*((1.-cap)*exp(-sq((abs(u)-.91)*14.))*ga(v*2.7));
    // Thin, illuminated fold at the caustic. Ends flatten with the meniscus.
    float gate=sat(1.-u*u);
    // No synthetic speech loop. A level of zero leaves a thin moving reflection.
    float amp = sat(voice)*smoothstep(.06,.27,age)*(1.-smoothstep(.0,.24,releaseT));
    // A soft ivory caustic with blue and amber edges. A new syllable
    // sweeps one end upward before the sustained vowel broadens the crest.
    float attack = min(amp*2.,sat(onset));
    // Signed position makes a single wave cross the centre without a cusp.
    // The light follows the same orbit at every voice level.
    float phase = age*4.85;
    float curve = gate*gate;
    float sweepX = .72*sin(phase);
    float focus = ga((u-sweepX)*2.65);
    float crest = .102 + gate*((.021+.075*amp)*sin(2.9*u-phase)
        + .035*attack*cos(3.6*u-phase*1.35) - .015*amp);
    float dz = v-crest;
    float spread = .013 + gate*(.026+.037*amp+.016*attack+.014*focus);
    float light = smoothstep(.04,.93,gate)*beam*sat(1.-closing*1.5)*smoothstep(.085,.29,age);
    float core = light*(.78+.22*focus)*ga(dz/spread);
    float flip = sin(phase+u*2.7);
    float fringeWidth = .022+.018*amp;
    float cool = ga((dz+spread*.83*flip)/fringeWidth);
    float warm = ga((dz-spread*.86*flip)/fringeWidth);
    float3 fringes = float3(.19,.62,1.)*cool + float3(1.,.61,.14)*warm;
    float haze = light*smoothstep(-.52,-.26,v)*ga(dz/(.16+.10*amp));
    col = addlight(col,float3(.90,.92,1.)*haze*(.32+.18*amp));
    col = addlight(col,fringes*light*(.48+.29*amp));
    col = addlight(col,float3(1.,.962,.913)*core*(.65+.24*amp));
    col += float3(.11,.069,.038)*light*ga((dz-.104)*7.);
    col+=float3(.138,.218,.36)*shine*ga((v-.18)*3.8)*gate*beam;
    // Put the moving colour on the two lips, leaving a bright white centre.
    // Ease out near the bevel to keep the silhouette stable.
    float spectral = .5+.5*cos(phase+u*4.8);
    float3 upper = mix(float3(.51,.20,1.),float3(.025,.83,1.),spectral);
    float3 bottom = mix(float3(1.,.12,.42),float3(1.,.69,.035),spectral);
    float width = .016+.029*amp;
    float3 prism = upper*ga((dz+spread*1.13)/width)+bottom*ga((dz-spread*1.13)/width);
    float heat = (.11+.53*amp+.11*attack)*light*(.74+.26*focus);
    float weight = heat*max(prism.r,max(prism.g,prism.b));
    col = col*(1.-weight)+prism*heat;
    float flash=ga((age-.19)*16.)+ga((releaseT-.274)*20.);

    float funnel=ga((v+.11)*15.)*throat;
    col+=float3(1.,.873,.76)*funnel*(.88-.73*ax);
    col+=float3(.36,.51,.77)*throat*ga((v+.11)*5.5)*ga((ax-.3)*2.1);

    col+=float3(.95,.98,1.)*flash*(ga(v*13.)*.38+.25*ga(v*3.2))*ga(u*1.32);
    // Separate the transmitted scene from its reflection for Android's
    // premultiplied surface compositor, with the same highlight roll-off.
    col = max(col,float3(0.));
    col = min(col,float3(.82))+.18*(1.-exp(-5.5555*max(col-.82,0.)));
    float a = 1.-pass*dim*(1.-polish)*(1.-sat(spec))*(1.-.96*core);
    a = max(a,max(col.r,max(col.g,col.b)));
    return half4(mix(outside,mix(panel(surface.x,v,u),float4(col,a),wave),edge));
}
"""
    // Bound exclusively to the launcher's own content, never a screen capture.
    // Keep displacement on small GPUs, skip colour splitting and multi-tap blur.
    const val LIGHT_LENS = PROFILE + """
uniform shader content;
half4 main(float2 p) {
    float2 pos = p-center;
    if (abs(pos.x)>size.x*1.14 || abs(pos.y)>size.y) return half4(0.);
    float4 surface = profile(pos);
    if (surface.x<=0.) return half4(0.);
    float edge = smoothstep(0.,2.,surface.x);
    float lip = 1.-smoothstep(0.,size.y*.26,surface.x);
    float2 side = sign(pos)*max(abs(pos)-size+radius,0.);
    side /= max(1.,length(side));
    float2 delta = -pos*(.15*wave+.034*card)+mix(side,surface.yz,wave)*(lip*size.y*.16);
    float u = sat(surface.x/size.y);
    float bend = 1.-sqrt(u*(2.-u));
    float2 normal = sign(pos)*max(abs(pos)-max(size-radius,0.),0.);
    normal /= max(1.,length(normal));
    delta += sat(1.-wave-card)*(normal*size.y*.74*bend +
        float2(-pos.x*.07,size.y*.24*smoothstep(-.3,.85,pos.y/size.y)));
    return content.eval(p+edge*delta)*half(edge);
}
"""
    const val LENS = PROFILE + """
uniform shader content;

float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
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
    half4 base = content.eval(coordinate);
    half4 red = content.eval(coordinate + delta*.67);
    half4 blue = content.eval(coordinate - delta*.67);
    return half4(min(red.r,base.a),base.g,min(blue.b,base.a),base.a);
}

half4 main(float2 p) {
    float2 pos = p-center;
    // The original content is already on screen behind this local layer.
    // Avoid re-painting it outside the lens or beyond the animated edges.
    if (p.y<originY-80.*unit || abs(pos.x)>size.x*1.14 || abs(pos.y)>size.y) return half4(0.);
    float4 surface = profile(pos);
    float sd = surface.x;
    if (sd<=0.) return half4(0.);
    float2 uv = pos/size;
    float u = uv.x;
    float v = uv.y;
    float len = surface.w;
    float2 normal = surface.yz;
    float bend = 1.-sqrt(sat(1.-len*len));
    float fall = bend*bend;
    float sweep = smoothstep(.78,1.,len);
    float depth = depthAt(time,releaseT);
    float pull = depth*(1.-.5*smoothstep(.055,.327,releaseT));
    float swing = sin(2.9*u-4.85*time);
    float dv = (.025*swing+.020*sin(5.4*time)-.088*dentAt(time,releaseT))*(1.-len*len);
    float xsrc = pos.x*(.71+.85*u*u+.19*v-.28*v*v-.26*fall)+size.x*(.14*bend*normal.x+.026*swing*v*u);
    float ysrc = size.y*(.026+v*1.06+.47*v*v-.38*u*u+.50*bend*normal.y-.28*fall+dv);
    float2 src = float2(xsrc*(1.-.44*sweep),ysrc*(1.-.20*sweep));
    float moving = ga((time-.335)*6.7)+ga((releaseT-.265)/.075);
    float ripple = moving*sin(10.*len-25.*(time+max(0.,releaseT)))*.07;
    float2 offset = pull*(src-pos+pos*ripple);
    float2 n = sign(pos)*max(abs(pos)-size+radius,0.);
    n /= max(1.,length(n));
    float refraction = nativeGlassDisplacement(-sd,1./size.y,size.y*.56);
    float2 foot = float2(-pos.x*.065,min(size.y*.16,unit*59.))*smoothstep(.02,1.,v) +
        n*min(min(size.y*.19,unit*55.),refraction*.58);
    float edge = smoothstep(0.,2.,sd);
    // Bend the top row into the transparent belly of the lens.
    offset.y += size.y*.18*pull*smoothstep(.02,.38,v)*(1.-smoothstep(.65,1.,len));
    // The processing capsule is the third optical state. Preserve the
    // rounded-rectangle normal while it stretches into the result panel.
    float capsule = sat(1.-wave-card);
    // Extended straight sides still have a vertical normal. The corner
    // normal alone gives no displacement through the center of the field.
    float2 searchN = float2(pos.x-clamp(pos.x,-max(0.,size.x-radius),max(0.,size.x-radius)),pos.y);
    searchN /= max(1.,length(searchN));
    float2 search = float2(-pos.x*.075, size.y*.26*smoothstep(-.3,.85,v))+
        searchN*refraction*1.52;
    search.x += size.y*.06*sin(u*4.4)*smoothstep(.1,.94,v);
    float2 ray = p+edge*(wave*offset+card*foot+capsule*search);
    float split = (wave*pull*(.24+2.7*fall)+capsule*2.7*refraction/size.y)*unit;
    normal = mix(normal,searchN,capsule);
    half4 c = split>.55*unit ? nativeGlassAberrate(ray,split*normal,0.) : content.eval(ray);
    if (card>.001 && split<=.55*unit) {
        float2 delta = n*card*min(2.,refraction*.058);
        c = half4(content.eval(ray+delta).r,c.g,content.eval(ray-delta).b,c.a);
    }
    // Approximate the concept's mip chain with four extra taps at the rim
    // and horizon only. Keep the central scene in focus.
    float soft = wave*pull*(ga((v-.007)*4.95)+smoothstep(.81,1.008,len));
    float footBlur = (card+.52*capsule)*smoothstep(.08,.49,v)*(1.-smoothstep(.50,.86,v));
    if (soft+footBlur>.12) {
        float2 delta = float2(unit*soft*3.1+size.x*.008*footBlur,0.);
        half4 blur = (content.eval(ray+delta)+content.eval(ray-delta)
            +content.eval(ray+delta.yx)+content.eval(ray-delta.yx))*.25;
        c = mix(c,blur,half(min(.68,.48*soft+.75*footBlur)));
    }
    return min(c,half4(c.a))*half(edge);
}
"""
}
