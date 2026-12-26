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
        if(!welcome.getBoolean("scope_guide_v1",false)){
            new SetupGuide(welcome).show();
        }
    }

    // Informational only. The guide never changes module scope or requests root.
    final class SetupGuide extends GlassAlert {
        final SharedPreferences prefs;
        final LinearLayout page=box(false);
        final TextView next,back;
        final String[] titles={"Welcome to Liquid Bar Tabs","Using a modded app?","Choose your apps","Make it yours"};
        final String[] notes={
            "Customize your tabs with Liquid Glass. This guide won’t change any of your settings.\n\nCreated by s23_hype",
            "Leave modified apps unchecked in Liquid Bar Tabs’ LSPosed scope. If one is already selected, uncheck it.\n\nFor example, skip modded WhatsApp even if it appears as WhatsApp. Overlapping changes can cause crashes or missing tabs.",
            "In LSPosed, open Modules → Liquid Bar Tabs. Enable the module and check only the supported, unmodified apps you want to customize. Review any preselected apps.\n\nKernelSU and Magisk manage root access. You don’t need to grant root to the apps you select.",
            "Open a supported app in Liquid Bar Tabs to adjust its appearance. Close and reopen that app to see your changes.\n\nIf it stops opening, uncheck it in LSPosed and restart it. For help, visit @s23_hype."
        };
        int step;
        SetupGuide(SharedPreferences p){
            super("Quick setup",new LinearLayout(Tabs.this.a),true);
            prefs=p;
            setCanceledOnTouchOutside(false);
            page.setGravity(Gravity.CENTER);
            ((LinearLayout)bodyView).addView(page,new LinearLayout.LayoutParams(-1,-2));
            next=button("Continue",()->{
                if(step==titles.length-1){
                    prefs.edit().putBoolean("seen",true).putBoolean("scope_guide_v1",true).remove("guide_step").apply();
                    dismiss();
                }else display(step+1);
            });
            back=button("Back",()->display(step-1));
            button("Open Telegram",Tabs.this::telegram);
            display(Math.min(titles.length-1,Math.max(0,p.getInt("guide_step",0))));
        }
        void display(int index){
            if(index<0||index>=titles.length||closing)return;
            int direction=index<step?-1:1;
            step=index;
            prefs.edit().putInt("guide_step",step).apply();
            page.animate().cancel();
            page.removeAllViews();
            LinearLayout progress=box(true);
            progress.setGravity(Gravity.CENTER);
            for(int i=0;i<titles.length;i++){
                View segment=new View(a);
                segment.setBackground(bg(i<=step?BLUE:0x44ffffff,3));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(36),dp(5));
                lp.setMargins(dp(3),0,dp(3),dp(12));
                progress.addView(segment,lp);
            }
            page.addView(progress);
            page.addView(text("Step "+(step+1)+" of "+titles.length,14,MUTED,false));
            TextView title=text(titles[step],20,step==1?0xffffcf85:INK,true);
            title.setGravity(Gravity.CENTER);
            title.setPadding(0,dp(10),0,dp(10));
            title.setAccessibilityHeading(true);
            page.addView(title);
            TextView note=text(notes[step],16,INK,false);
            note.setLineSpacing(dp(3),1f);
            note.setGravity(Gravity.START);
            page.addView(note,new LinearLayout.LayoutParams(-1,-2));
            next.setText(step==titles.length-1?"Finish":"Continue");
            back.setVisibility(step==0?View.GONE:View.VISIBLE);
            container.scrollTo(0,0);
            page.setAlpha(1f);
            page.setTranslationX(0);
            if(isShowing()){
                title.announceForAccessibility(title.getText());
                if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                    page.setTranslationX(dp(32)*direction*(page.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1));
                    page.setAlpha(0f);
                    page.animate().translationX(0f).alpha(1f).setDuration(AlertTiming.DurationMillis)
                        .setInterpolator(f->AlertTiming.INSTANCE.timing(f)).start();
                }
            }
        }
        @Override public void onBackPressed(){
            if(step>0)display(step-1);else super.onBackPressed();
        }
    }
    class GlassAlert extends Dialog {
        final View bodyView;
        final ScrollView container=new ScrollView(a);
        boolean closing;
        private final LinearLayout panel=box(false);

        private android.animation.ValueAnimator fade;
        GlassAlert(String title, View body, boolean welcome){
            super(a,android.R.style.Theme_Material_Dialog_NoActionBar);
            bodyView=body;
            Window window=getWindow();
            window.setWindowAnimations(0);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0);
            panel.setGravity(Gravity.CENTER);
            panel.setPadding(dp(20),dp(24),dp(20),dp(14));
            GradientDrawable glassPanel=bg(0xea132138,32);
            glassPanel.setStroke(dp(1),0x60daefff);
            panel.setBackground(glassPanel);
            panel.setClipToOutline(true);
            TextView label=text(title,21,INK,true);
            label.setGravity(Gravity.CENTER);panel.addView(label);
            body.setPadding(dp(4),dp(15),dp(4),dp(18));
            panel.addView(body,new LinearLayout.LayoutParams(-1,-2));
            if(!welcome)button("Done",this::dismiss);
            container.addView(panel);
            setContentView(container);
            setCanceledOnTouchOutside(true);
        }
        TextView button(String title,Runnable action){
            TextView item=text(title,16,BLUE,true);
            item.setGravity(Gravity.CENTER);
            item.setBackground(bg(0x223ebaff,26));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(50));lp.topMargin=dp(6);
            panel.addView(item,lp);item.setOnClickListener(v->{if(!closing)action.run();});
            return item;
        }
        public void show(){
            super.show();
            Window w=getWindow();
            Rect bounds=a.getWindowManager().getCurrentWindowMetrics().getBounds();
            w.setLayout(Math.min(dp(360),Math.max(dp(160),bounds.width()-dp(32))),-2);
            w.setBackgroundBlurRadius(dp(28));
            panel.setAlpha(0);panel.setScaleX(AlertTiming.InitialScale);panel.setScaleY(AlertTiming.InitialScale);
            animatePanel(true);
        }
        void animatePanel(boolean opening){
            if(fade!=null)fade.cancel();
            float initial=panel.getAlpha();
            fade=android.animation.ValueAnimator.ofFloat(initial,opening?1f:0f);
            fade.setDuration(AlertTiming.DurationMillis);
            fade.setInterpolator(f->AlertTiming.INSTANCE.timing(f));
            fade.addUpdateListener(v->{
                float alpha=(Float)v.getAnimatedValue();
                panel.setAlpha(alpha);
                getWindow().setDimAmount(alpha*.42f);
                if(opening){
                    float scale=AlertTiming.InitialScale+(1-AlertTiming.InitialScale)*alpha;
                    panel.setScaleX(scale);panel.setScaleY(scale);
                }
            });
            if(!opening)fade.addListener(new android.animation.AnimatorListenerAdapter(){
                public void onAnimationEnd(android.animation.Animator animator){finishAlert();}
            });
            fade.start();
        }
        void finishAlert(){super.dismiss();}
        public void dismiss(){
            if(a.isFinishing()||a.isDestroyed()||!isShowing()){super.dismiss();return;}
            if(!closing){closing=true;animatePanel(false);}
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
            new GlassAlert("Contributors",body,false).show();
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
