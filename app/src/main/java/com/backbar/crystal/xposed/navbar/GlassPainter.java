package com.backbar.crystal.xposed.navbar;
import android.graphics.*;
import android.view.View;

/** Independent capsule-specific refraction, sampled from a cropped live backdrop. */
final class GlassPainter {
    private static final String SOURCE =
        "uniform shader backdrop;\n" +
        "uniform float2 origin;\n" +
        "uniform float2 extent;\n" +
        "uniform float2 sampleOrigin;\n" +
        "uniform float2 sampleScale;\n" +
        "uniform float blur;\n" +
        "uniform float bend;\n" +
        "uniform float rim;\n" +
        "uniform float tone;\n" +
        "half4 at(float2 p) { return backdrop.eval((p-sampleOrigin)*sampleScale); }\n" +
        "half4 softened(float2 p) {\n" +
        "    half4 c=at(p)*0.20;\n" +
        "    c+=(at(p+float2(blur,0))+at(p-float2(blur,0))+at(p+float2(0,blur))+at(p-float2(0,blur)))*0.12;\n" +
        "    c+=(at(p+float2(blur,blur))+at(p+float2(-blur,blur))+at(p+float2(blur,-blur))+at(p-float2(blur,blur)))*0.08;\n" +
        "    return c;\n" +
        "}\n" +
        "half4 main(float2 p) {\n" +
        "    float radius=max(0.5,extent.y*0.5);\n" +
        "    float2 q=p-origin-extent*0.5;\n" +
        "    float straight=max(0.0,extent.x*0.5-radius);\n" +
        "    float2 d=float2(q.x-clamp(q.x,-straight,straight),q.y);\n" +
        "    float len=length(d);\n" +
        "    float2 n=d/max(len,0.01);\n" +
        "    float t=clamp(len/radius,0.0,1.0);\n" +
        "    half4 c;\n" +
        "    if(bend>0.0) {\n" +
        "        // Curved capsule lens, strong around the edge, clear at the center.\n" +
        "        float profile=t*t*(0.35+0.65*t);\n" +
        "        float2 offset=-n*bend*profile;\n" +
        "        float2 pos=p+offset;\n" +
        "        c=at(pos)*0.56;\n" +
        "        c+=(at(pos+float2(blur,0))+at(pos-float2(blur,0))+at(pos+float2(0,blur))+at(pos-float2(0,blur)))*0.11;\n" +
        "        c.r=mix(c.r,at(p+offset*1.12).r,half(0.46));\n" +
        "        c.b=mix(c.b,at(p+offset*0.88).b,half(0.46));\n" +
        "        half luma=dot(c.rgb,half3(0.2126,0.7152,0.0722));\n" +
        "        c.rgb=mix(half3(luma),c.rgb,half(1.12));\n" +
        "        float edge=smoothstep(0.74,1.0,t);\n" +
        "        float glint=smoothstep(0.88,1.0,t);\n" +
        "        float light=max(0.0,dot(n,float2(-0.40,-0.9165)));\n" +
        "        float shade=max(0.0,dot(n,float2(0.40,0.9165)));\n" +
        "        c.rgb=mix(c.rgb,half3(mix(0.97,0.10,tone)),half(0.07));\n" +
        "        c.rgb+=half3(rim*(edge*light*0.25+glint*0.11));\n" +
        "        c.rgb-=half3(rim*edge*shade*0.22);\n" +
        "    } else {\n" +
        "        c=softened(p);\n" +
        "        c.rgb=mix(c.rgb,half3(mix(0.95,0.10,tone)),half(0.20));\n" +
        "    }\n" +
        "    return half4(clamp(c.rgb,half3(0.0),half3(1.0)),1.0);\n" +
        "}\n";
    private RuntimeShader shader;
    private Bitmap last;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private boolean failed;
    private final int[] xy=new int[2];
    boolean draw(Canvas c,RectF r,PillConfig cfg,float dark,int alpha,View owner,NavBackdrop.Frame f){
        if(failed||f==null||!c.isHardwareAccelerated()||r.isEmpty()||f.bitmap.isRecycled())return false;
        xy[0]=0;xy[1]=0;if(owner!=null)owner.getLocationOnScreen(xy);
        try{
            if(shader==null)shader=new RuntimeShader(SOURCE);
            if(last!=f.bitmap){
                shader.setInputShader("backdrop",new BitmapShader(f.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP));
                last=f.bitmap;
            }
            shader.setFloatUniform("origin",r.left,r.top);
            shader.setFloatUniform("extent",r.width(),r.height());
            shader.setFloatUniform("sampleOrigin",f.crop.left-xy[0],f.crop.top-xy[1]);
            shader.setFloatUniform("sampleScale",f.bitmap.getWidth()/(float)f.crop.width(),f.bitmap.getHeight()/(float)f.crop.height());
            boolean glass=cfg.style()==3;
            shader.setFloatUniform("blur",cfg.range("blur",0,30)*(glass?0.17f:0.72f));
            shader.setFloatUniform("bend",glass?r.height()*1.35f*cfg.range("refraction",0,100)/100f:0f);
            shader.setFloatUniform("rim",glass?cfg.range("rim",0,100)/100f:0f);
            shader.setFloatUniform("tone",cfg.get("contrast")==1?0f:cfg.get("contrast")==2?1f:Math.max(0f,Math.min(1f,dark)));
            paint.setShader(shader);paint.setAlpha(Math.round(alpha*cfg.range("opacity",0,100)/100f));
            c.drawRoundRect(r,r.height()/2f,r.height()/2f,paint);
            return true;
        }catch(Throwable e){
            failed=true;android.util.Log.w("S23NavBar","Glass shader unsupported; using iOS fallback",e);return false;
        }
    }
    void clear(){if(last==null)return;last=null;shader=null;paint.setShader(null);}
}
