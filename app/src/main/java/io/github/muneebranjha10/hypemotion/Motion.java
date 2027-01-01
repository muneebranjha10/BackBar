package io.github.muneebranjha10.hypemotion;

/** Geometry in launcher window coordinates. One reusable state per transition. */
public final class Motion {
    public float x, y, w, h, radius, icon, window, fraction;
    private static float mix(float a,float b,float t) { return a+(b-a)*t; }
    private static float clamp(float x) { return Math.min(1f,Math.max(0f,x)); }
    static float smooth(float u) { u=clamp(u);return u*u*(3-2*u); }
    private static float range(float a,float b,float u) { return smooth((u-a)/(b-a)); }
    private static float curve(float t,float a,float b,float v,float z) {
        return mix(a,b,smooth(t))+t*(1-t)*((1-t)*v-t*z);
    }
    private void crossfade(float show) {
        icon=1-range(.015f,.53f,show);
        window=range(.12f,.985f,show);
    }
    public static boolean supported(float sw,float sh,float iw,float ih,float ww,float wh) {
        return sw>=320 && sh>sw && iw>=sw*.041f && iw<=sw*.32f && ih>iw*.77f &&
            ih<iw*1.29f && ww>=sw*.39f && ww<=sw*1.15f && wh>=sh*.35f &&
            wh<=sh*1.14f && wh>ww*1.13f;
    }
    public void open(float seconds,float ix,float iy,float iw,float ih,
                     float wx,float wy,float ww,float wh,float densityUnit) {
        // The launcher already plays the touch-down state. Start the expansion at lift-off.
        float t=Math.max(0,seconds);
        float k=1-(float)(Math.exp(-14*t)*(Math.cos(11*t)+(14d/11)*Math.sin(11*t)));
        if(t>=.58f) k=1;
        float p=clamp(k),sin=(float)Math.sin(Math.PI*p);
        float q=k+.09f*sin;
        x=mix(ix,wx,q);y=mix(iy,wy,k)-57*densityUnit*sin;
        w=mix(iw,ww,q);h=mix(ih,wh,k);
        // Keep the final surface covering the panel during the damped overshoot.
        if(k>=1){x=wx;y=wy;w=ww;h=wh;}
        fraction=p;
        radius=mix(iw*.38f,58*densityUnit,p)+59*densityUnit*sin;
        radius*=1-range(.87f,1,p);
        crossfade(range(.035f,.46f,p));
    }
    public void close(float seconds,float flight,float sx,float sy,float sw,float sh,
                      float ix,float iy,float iw,float ih,float unit,float vx,float vy) {
        float t=Math.max(0,seconds),u=t/flight;
        float direction=iy>=sy?1:-1;
        float shortPath=range(140*unit,530*unit,Math.abs(iy-sy));
        float endY=direction*(85+71*shortPath)*unit;
        float amplitude=Math.min(iw,ih)/170;
        if(u<1) {
            x=curve(u,sx,ix,vx,(ix-sx)*.11f);
            y=curve(u,sy,iy,vy,endY);
            float p=curve(u,1,0,-1.08f,-.07f);
            float f=(float)Math.sin(u*Math.PI);f*=f;
            w=mix(iw-3*amplitude,sw,p)+29*unit*f;
            h=mix(ih+7*amplitude,sh,p)-92*unit*f;
            radius=mix(.38235f*iw,112*unit,(float)Math.sqrt(p));
            fraction=p;
            crossfade(range(.026f,.32f,p));
        } else {
            float v=t-flight;
            float g=(float)Math.exp(-13*v)*(1-range(.15f,.31f,v));
            float b=g*(float)Math.sin(27*v);
            float a=g*(float)(5*Math.cos(33*v)+14*Math.sin(33*v));
            float r=g*(float)Math.sin(26*v);
            x=ix+(ix-sx)*.009f*b;
            y=iy+direction*(8+7*shortPath)*unit*b;
            w=iw+amplitude*(-.6f*a+24*r);
            h=ih+amplitude*(1.4f*a-26*r);
            radius=.3882353f*w;
            fraction=0;icon=1;window=0;
        }
    }
    public boolean valid(float sw,float sh) {
        return x>=0 && x<=sw && y>=0 && y<=sh && w>2 && h>2 && w<sw*1.18f &&
            h<sh*1.18f && radius>=0 && Float.isFinite(radius) && window>=0 &&
            window<=1 && icon>=0 && icon<=1;
    }
}
