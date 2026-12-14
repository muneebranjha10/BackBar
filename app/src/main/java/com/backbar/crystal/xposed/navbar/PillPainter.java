package com.backbar.crystal.xposed.navbar;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;

final class PillPainter {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix=new Matrix();
    private LinearGradient fade;
    private float fadeWidth=-1;
    private int fadeA,fadeB;
    static int mix(int a,int b,float f) {
        float t=Math.max(0f,Math.min(1f,f));
        return Color.rgb(Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),
            Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),
            Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));
    }
    private static float phase(int hundredths) {
        long period=Math.max(100L,hundredths*10L);
        return (SystemClock.uptimeMillis()%period)/(float)period;
    }
    int adaptive(PillConfig c,float dark) {
        switch(c.range("contrast",0,2)) {
            case 1:return 0xffffffff;
            case 2:return 0xff111111;
            default:return mix(0xffffffff,0xff111111,dark);
        }
    }
    void draw(Canvas canvas,RectF r,PillConfig c,float dark,int nativeAlpha) {
        if(r.width()<=0||r.height()<=0||nativeAlpha<=0) return;
        int style=c.style();
        int alpha=Math.round(nativeAlpha*c.range("opacity",0,100)/100f);
        int a=c.get("color1")|0xff000000,b=c.get("color2")|0xff000000;
        paint.setShader(null);
        paint.setColor(adaptive(c,dark));
        switch(style) {
            case 1: {
                if(fade==null||fadeWidth!=r.width()||fadeA!=a||fadeB!=b){
                    fadeWidth=r.width();fadeA=a;fadeB=b;
                    fade=new LinearGradient(0,0,fadeWidth,0,a,b,Shader.TileMode.MIRROR);
                }
                float t=phase(c.range("fade",20,2000))*2f;
                matrix.setTranslate(r.left+t*fadeWidth,r.top);fade.setLocalMatrix(matrix);
                paint.setColor(Color.WHITE);paint.setShader(fade);
                break;
            }
            default:break;
        }
        paint.setAlpha(alpha);
        float radius=r.height()/2f;
        canvas.drawRoundRect(r,radius,radius,paint);
        paint.setShader(null);
    }
}
