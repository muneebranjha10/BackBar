// Adapted for LiquidBar from Glass Cover 1.4 under Apache-2.0. See assets/licenses/GlassCover.txt.
package com.backbar.crystal.center;

import android.graphics.*;

/** Liquid glass: rounded-rect lens that bends, softens and lights whatever is behind it. */
final class Glass {
    private static final String SRC =
        "uniform shader sharp; uniform shader soft; uniform float4 r; uniform float rad;" +
        "uniform float band; uniform float power; uniform float frost; uniform float4 tint;" +
        "float sd(float2 p){ float2 h=(r.zw-r.xy)*.5; float2 q=abs(p-(r.xy+h))-h+rad;" +
        "  return length(max(q,0.))+min(max(q.x,q.y),0.)-rad; }" +
        "half4 main(float2 p){ float d=sd(p);" +
        "  float2 n=normalize(float2(sd(p+float2(1,0))-sd(p-float2(1,0)), sd(p+float2(0,1))-sd(p-float2(0,1)))+.0001);" +
        "  float t=clamp(1.+d/band,0.,1.); float2 s=p-n*t*t*power;" +
        "  float3 c=mix(float3(sharp.eval(s).rgb), float3(soft.eval(s).rgb), frost*(1.-t*.7));" +
        "  c.r=mix(c.r, sharp.eval(s-n*t*1.4).r, t*.5); c.b=mix(c.b, sharp.eval(s+n*t*1.4).b, t*.5);" +
        "  c=mix(c, tint.rgb, tint.a);" +
        "  float l=pow(abs(dot(n,normalize(float2(-.55,-.83)))),3.);" +
        "  c+=smoothstep(-2.5,-.5,d)*(.11+.38*l)+t*t*.045;" +
        "  return half4(c,1.); }";

    private static RuntimeShader create() {
        try { return new RuntimeShader(SRC); }
        catch (RuntimeException unsupported) { return null; }
    }
    private final RuntimeShader shader = create();
    private BitmapShader fallback;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    void source(Bitmap b, Bitmap blurred, int w, int h) {
        fallback = fit(b,w,h);
        if (shader == null) return;
        shader.setInputShader("sharp", fallback);
        shader.setInputShader("soft", fit(blurred, w, h));
    }

    static BitmapShader fit(Bitmap b, int w, int h) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR);
        float k = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate((w - b.getWidth() * k) / 2f, (h - b.getHeight() * k) / 2f);
        s.setLocalMatrix(m);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }

    static Bitmap blur(Bitmap b) {
        Bitmap soft = b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b;
        int w = soft.getWidth(), h = soft.getHeight();
        for (int d = 2; d <= 8; d *= 2) soft = Bitmap.createScaledBitmap(soft, Math.max(1, w / d), Math.max(1, h / d), true);
        return soft;
    }

    void draw(Canvas c, RectF r, float rad, float band, float power, float frost, int tint, float alpha) {
        if (alpha <= 0.01f) return;
        if (shader == null || !c.isHardwareAccelerated()) {
            paint.setShader(fallback);
            paint.setAlpha((int)(255*Math.min(1f,alpha)));
            c.drawRoundRect(r,rad,rad,paint);
            paint.setShader(null);
            paint.setColor(tint);
            paint.setAlpha((int)(Color.alpha(tint)*alpha));
            c.drawRoundRect(r,rad,rad,paint);
            return;
        }
        shader.setFloatUniform("r", r.left, r.top, r.right, r.bottom);
        shader.setFloatUniform("rad", rad);
        shader.setFloatUniform("band", band);
        shader.setFloatUniform("power", power);
        shader.setFloatUniform("frost", frost);
        shader.setFloatUniform("tint", Color.red(tint) / 255f, Color.green(tint) / 255f, Color.blue(tint) / 255f, Color.alpha(tint) / 255f);
        paint.setShader(shader);
        paint.setAlpha((int) (255 * Math.min(1f, alpha)));
        c.drawRoundRect(r, rad, rad, paint);
    }
}
