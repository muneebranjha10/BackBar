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
    private float depth;
    private boolean pressed;
    private static final String AGSL=
        "uniform shader scene; uniform float2 size; uniform float2 focus; uniform float power; uniform float radius;"+
        "half4 main(float2 p){ float2 uv=p/size; float2 d=(p-focus)/radius; float r=length(d);"+
        "float lens=power*(1.0-smoothstep(0.15,1.0,r)); float2 q=p-d*(radius*0.055*lens);"+
        "half4 c=scene.eval(q); float3 rgb=float3(c.rgb); float hi=max(rgb.r,max(rgb.g,rgb.b)); float lo=min(rgb.r,min(rgb.g,rgb.b));"+
        "float neutral=1.0-smoothstep(0.015,0.095,hi-lo); float dark=1.0-smoothstep(0.17,0.45,hi);"+
        "float2 a=uv-float2(.10,.18);float2 b=uv-float2(.94,.72);"+
        "float3 sky=float3(.022,.042,.096)+float3(.025,.22,.30)*exp(-dot(a,a)*9.)+float3(.19,.076,.31)*exp(-dot(b,b)*8.);"+
        "float card=smoothstep(.035,.11,hi); float3 tint=sky*(1.-.37*card)+float3(.067,.099,.142)*card;"+
        "rgb=mix(rgb,tint,dark*neutral); float paper=neutral*smoothstep(.87,.98,lo);"+
        "rgb=mix(rgb,float3(.90,.95,1.)+sky*.13,paper);"+
        "float rim=power*exp(-abs(r-.80)*32.); rgb+=float3(.29,.73,1.)*(.14*lens+.24*rim);"+
        "return half4(half3(clamp(rgb,0.,1.))*c.a,c.a);}";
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
        try{
            glass=new RuntimeShader(AGSL);
            glass.setFloatUniform("radius",(float)dp(78));
            glass.setFloatUniform("focus",0f,0f);
            surface.addOnLayoutChangeListener((v,l,t,r,b,x,y,z,w)->render());
            surface.post(this::render);
        }catch(RuntimeException e){disable(e);}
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
            glass.setFloatUniform("size",(float)surface.getWidth(),(float)surface.getHeight());
            glass.setFloatUniform("power",depth);
            surface.setRenderEffect(RenderEffect.createRuntimeShaderEffect(glass,"scene"));
        }catch(RuntimeException e){disable(e);}
    }
    public static void touch(MotionEvent event){
        Tabs t=active();
        if(t==null||t.glass==null||!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        try{t.onTouch(event);}catch(RuntimeException ex){t.disable(ex);}
    }
    void onTouch(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
            int[] origin=new int[2];surface.getLocationInWindow(origin);
            glass.setFloatUniform("focus",e.getX()-origin[0],e.getY()-origin[1]);
            if(action==MotionEvent.ACTION_MOVE){if(pressed)render();return;}
        }else if(action!=MotionEvent.ACTION_UP&&action!=MotionEvent.ACTION_CANCEL)return;
        pressed=action==MotionEvent.ACTION_DOWN;
        if(motion!=null)motion.cancel();
        float start=depth,target=pressed?1f:0f;
        motion=android.animation.ValueAnimator.ofFloat(0f,1f);
        motion.setDuration(pressed?430:550);
        motion.setInterpolator(null);
        motion.addUpdateListener(v->{
            float f=v.getAnimatedFraction();
            // Damped toolbar response with a critically damped release.
            double z=pressed?.75:1.0,w=Math.sqrt(pressed?228.125102:157.91367);
            double u=f*v.getDuration()*.001*w,k=Math.sqrt(1-z*z);
            double residual=Math.exp(-z*u)*(pressed?Math.cos(k*u)+z/k*Math.sin(k*u):1+u);
            depth=f>=1?target:target+(start-target)*(float)residual;
            render();
        });
        motion.start();
    }
}
