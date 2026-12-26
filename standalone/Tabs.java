package tabs;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;

public final class Tabs {
    private static final int INK=0xfff4f7ff, MUTED=0xffb3b5bb, BLUE=0xff82c4ff, PANEL=0xff19191d;
    private final Activity a;
    private static java.lang.ref.WeakReference<Tabs> current=new java.lang.ref.WeakReference<>(null);
    private View surface;
    private RuntimeShader glass;
    private android.animation.ValueAnimator motion;
    private final LiquidMenuSpring glow=new LiquidMenuSpring(.001f,.01f);
    private final LiquidMenuSpring spread=new LiquidMenuSpring(.001f,.01f);
    private float x,y;
    private boolean pressed;
    public static void show(Activity host){
        Tabs tabs=new Tabs(host);
        current=new java.lang.ref.WeakReference<>(tabs);
        tabs.surface.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){if(tabs.motion!=null)tabs.motion.cancel();}
        });
    }
    Tabs(Activity host){
        a=host;
        a.setTitle("Liquid Bar Tabs");
        surface=a.findViewById(android.R.id.content);
        try(InputStream stream=a.getAssets().open("press.agsl")){
            glass=new RuntimeShader(new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
        }catch(IOException|RuntimeException e){android.util.Log.e("LiquidBarTabs","Press renderer",e);}
        SharedPreferences welcome=a.getSharedPreferences("tabs_welcome",0);
        if(!welcome.getBoolean("seen",false)){
            new AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert).setTitle("Welcome to Liquid Bar Tabs")
            .setMessage("Created by s23_hype\n\nJoin @s23_hype on Telegram for updates and support.")
            .setPositiveButton("Open Telegram",(d,w)->telegram()).setNegativeButton("Continue",null)
            .setOnDismissListener(d->welcome.edit().putBoolean("seen",true).apply()).show();
        }
    }
    int dp(int v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean row){LinearLayout l=new LinearLayout(a);l.setOrientation(row?0:1);if(row)l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    GradientDrawable bg(int color,int r){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(r));return g;}
    TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(a);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    void telegram(){try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/s23_hype")));}catch(Exception e){Toast.makeText(a,"Telegram  @s23_hype",1).show();}}
    static Tabs active(){Tabs t=current.get();return t==null||t.a.isDestroyed()||t.a.isFinishing()?null:t;}
    public static void channel(){Tabs t=active();if(t!=null)t.telegram();}
    public static void credit(){Tabs t=active();if(t!=null)t.contributor();}
    void contributor(){
            LinearLayout body=box(false);body.setGravity(Gravity.CENTER);body.setPadding(dp(24),dp(16),dp(24),dp(20));
            try(InputStream in=a.getAssets().open("freddy.webp")){
                ImageView photo=new ImageView(a);photo.setImageBitmap(BitmapFactory.decodeStream(in));photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                photo.setBackground(bg(PANEL,60));photo.setClipToOutline(true);photo.setContentDescription("Freddy");body.addView(photo,dp(112),dp(112));
            }catch(IOException ignored){}
            body.addView(text("Freddy",23,INK,true));
            TextView thanks=text("Freddy, your help made it possible for me to build Liquid Bar Tabs. Thank you so much for being part of it.\n\n— s23_hype",16,INK,false);thanks.setGravity(Gravity.CENTER);thanks.setPadding(0,dp(12),0,0);body.addView(thanks);
            new AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert).setTitle("Contributors").setView(body).setPositiveButton("Done",null).show();
    }
    void disable(RuntimeException e){
        glass=null;surface.setRenderEffect(null);
        android.util.Log.w("LiquidBarTabs","Glass effect unavailable",e);
    }
    void render(){
        if(glass==null||surface.getWidth()==0||surface.getHeight()==0)return;
        try{
            if(glow.getValue()<=0){surface.setRenderEffect(null);return;}
            float w=surface.getWidth(),h=surface.getHeight(),density=a.getResources().getDisplayMetrics().density;
            float min=Math.min(w,h),radius=Math.min(.75f*min,80f*density)*(1+3*clamp(spread.getValue()));
            boolean compact=Math.max(w,h)/density<120;
            float flex=compact?0:clamp((min/density-44)/116);
            float alpha=clamp(glow.getValue());
            boolean dark=(a.getResources().getConfiguration().uiMode&48)==32;
            glass.setFloatUniform("pressCenter",Math.max(0,Math.min(w,x)),Math.max(0,Math.min(h,y)));
            glass.setFloatUniform("pressRadius",radius,radius);
            glass.setFloatUniform("pressOpacity",alpha*(1-flex),alpha*(compact?1:.3f-.1f*flex));
            glass.setFloatUniform("pressDodgeGain",1f/(1f-(dark?.75f:.4f)));
            glass.setFloatUniform("pressBounds",0,0,w,h);
            glass.setFloatUniform("pressRoundBounds",0);
            glass.setFloatUniform("pressWashRadii",0,0);
            surface.setRenderEffect(RenderEffect.createRuntimeShaderEffect(glass,"content"));
        }catch(RuntimeException e){disable(e);}
    }
    public static void touch(MotionEvent event){
        Tabs t=active();
        if(t==null||t.glass==null||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        try{t.onTouch(event);}catch(RuntimeException ex){t.disable(ex);}
    }
    static float clamp(float n){return Math.max(0,Math.min(1,n));}
    void onTouch(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
            int[] origin=new int[2];surface.getLocationInWindow(origin);
            x=e.getX()-origin[0];y=e.getY()-origin[1];
            if(action==MotionEvent.ACTION_MOVE){if(pressed)render();return;}
        }else if(action!=MotionEvent.ACTION_UP&&action!=MotionEvent.ACTION_CANCEL)return;
        pressed=action==MotionEvent.ACTION_DOWN;
        if(motion!=null)motion.cancel();
        if(action==MotionEvent.ACTION_CANCEL){glow.reset(0);spread.reset(0);render();return;}
        if(pressed){glow.target(1,SourceMotionKt.glowIn());spread.reset(0);}
        else{glow.target(0,SourceMotionKt.glowOut());spread.target(1,SourceMotionKt.spread());}
        motion=android.animation.ValueAnimator.ofFloat(0f,1f);
        motion.setDuration(1200);motion.setInterpolator(null);
        motion.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener(){
            long last;
            public void onAnimationUpdate(android.animation.ValueAnimator v){
                long now=v.getCurrentPlayTime();
                float dt=Math.max(0,now-last)*.001f;last=now;
                glow.advance(dt);spread.advance(dt);
                if(v.getAnimatedFraction()>=1){glow.finish();spread.finish();}
                render();
                if(glow.isSettled()&&spread.isSettled())v.cancel();
            }
        });
        motion.start();
    }
}
