package tabs;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.inspector.WindowInspector;

/** Gallery-only bridge. Leave the dialog and all of its interactive views native. */
final class GalleryGlass {
    private static final String PKG="com.sec.android.gallery3d";

    static View id(View root,String name) {
        int id=root.getResources().getIdentifier(name,"id",PKG);
        return id==0?null:root.findViewById(id);
    }

    static void hideIndicators(ViewGroup row) {
        int id=row.getResources().getIdentifier("indicator","id",PKG);
        if(id==0)return;
        for(int i=0;i<row.getChildCount();i++){
            View v=row.getChildAt(i).findViewById(id);
            if(v!=null && v.getClass().getName().startsWith("com.google.android.material.tabs.SeslTab")
                    && v.getAlpha()!=0f)v.setAlpha(0f);
        }
    }

    static boolean select(ViewGroup row,View tab) {
        if(!tab.isEnabled() || !tab.isAttachedToWindow())return false;
        View host=(View)row.getParent();
        boolean menu=false;
        try {
            Class<?> type=host.getClass();
            Object menuTab=type.getMethod("getMenuTabView").invoke(host);
            menu=menuTab!=null && (menuTab==tab || (menuTab instanceof View && inside((View)menuTab,tab)));
            // Use the model at the real child index, including in RTL layouts.
            java.lang.reflect.Method at=type.getMethod("getTabAt",int.class);
            Object model=at.invoke(host,row.indexOfChild(tab));
            if(model!=null){
                type.getMethod("selectTab",at.getReturnType()).invoke(host,model);
                if(menu)watch(host);
                return true;
            }
        }catch(java.lang.reflect.InvocationTargetException invoked){
            // Never replay a partially dispatched selection.
            return true;
        }catch(ReflectiveOperationException | SecurityException ignored){}
        boolean handled=tab.performClick();
        if(menu || NativeTabs.menuLabel(tab,4))watch(host);
        return handled || tab.isSelected() || tab.isActivated();
    }

    private static boolean inside(View child,View parent){
        for(View v=child;v!=null;v=v.getParent() instanceof View?(View)v.getParent():null)
            if(v==parent)return true;
        return false;
    }

    private static void watch(View host){
        Context c=host.getContext();
        for(int i=0;i<12 && c instanceof ContextWrapper && !(c instanceof Activity);i++)
            c=((ContextWrapper)c).getBaseContext();
        if(!(c instanceof Activity))return;
        final Activity activity=(Activity)c;
        new Handler(Looper.getMainLooper()).post(new Runnable(){
            int attempts;
            public void run(){
                if(activity.isDestroyed() || activity.isFinishing())return;
                try{
                    Window w=activity.getWindow();
                    if((w.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0)return;
                    View decor=w.getDecorView();
                    for(View root:WindowInspector.getGlobalWindowViews()){
                        if(root==decor || !root.isShown() || !PKG.equals(root.getContext().getPackageName()))continue;
                        View list=id(root,"bottom_menu_list_view");
                        if(list==null || !list.isShown())continue;
                        View panel=id(root,"parentPanel");
                        if(panel==null)panel=id(root,"bottom_menu_container");
                        if(panel==null || !inside(list,panel) || panel.getWidth()==0 || panel.getHeight()==0)continue;
                        if(!(panel.getBackground() instanceof Surface))sample(w,decor,panel);
                        return;
                    }
                    if(++attempts<12)decor.postDelayed(this,40);
                }catch(RuntimeException ignored){ /* Keep Samsung's original dialog. */ }
            }
        });
    }

    // One downsampled copy of the underlying activity surface per menu opening.
    // No photo access, disk cache, or continuous capture.
    private static void sample(Window window,View decor,final View panel){
        int[] origin=new int[2],pos=new int[2];
        decor.getLocationOnScreen(origin);
        panel.getLocationOnScreen(pos);
        int x=Math.max(0,pos[0]-origin[0]), y=Math.max(0,pos[1]-origin[1]);
        int width=Math.min(panel.getWidth(),decor.getWidth()-x);
        int height=Math.min(panel.getHeight(),decor.getHeight()-y);
        if(width<64 || height<64)return;
        final Bitmap bitmap=Bitmap.createBitmap(width/8,height/8,Bitmap.Config.ARGB_8888);
        PixelCopy.request(window,new Rect(x,y,x+width,y+height),bitmap,
            new PixelCopy.OnPixelCopyFinishedListener(){
                public void onPixelCopyFinished(int result){
                    if(result!=PixelCopy.SUCCESS || !panel.isAttachedToWindow())return;
                    try {
                        boolean dark=(panel.getResources().getConfiguration().uiMode&48)==32;
                        Surface glass=new Surface(bitmap,dark,panel.getResources().getDisplayMetrics().density);
                        int l=panel.getPaddingLeft(),t=panel.getPaddingTop(),r=panel.getPaddingRight(),b=panel.getPaddingBottom();
                        panel.setBackground(glass);
                        panel.setPadding(l,t,r,b);
                    }catch(RuntimeException ignored){}
                }
            },new Handler(Looper.getMainLooper()));
    }

    private static final class Surface extends Drawable {
        final Paint paint=new Paint(1);
        final RuntimeShader shader;
        final float radius;
        Surface(Bitmap bitmap,boolean dark,float dp){
            radius=28f*dp;
            shader=new RuntimeShader(
                "uniform shader scene; uniform float2 size; uniform float2 tex; uniform float radius; uniform float dark;"+
                "half4 main(float2 p){float2 h=size*0.5;float2 q=abs(p-h)-h+radius;"+
                "float sd=length(max(q,0.0))+min(max(q.x,q.y),0.0)-radius;"+
                "float rim=smoothstep(-radius*0.62,0.0,sd);"+
                "float2 normal=sign(p-h)*max(q,0.0)/max(length(max(q,0.0)),0.001);"+
                "float2 uv=(p-normal*rim*radius*0.32)*tex/size;"+
                "half3 c=scene.eval(uv).rgb*0.2;"+
                "c+=(scene.eval(uv+float2(1.4,1.4)).rgb+scene.eval(uv-float2(1.4,1.4)).rgb+"+
                "scene.eval(uv+float2(-1.4,1.4)).rgb+scene.eval(uv-float2(-1.4,1.4)).rgb)*0.2;"+
                "half3 tint=mix(half3(0.98,0.99,1.0),half3(0.065,0.075,0.09),dark);"+
                "return half4(mix(c,tint,0.68)+rim*0.07+smoothstep(-2.5,0.0,sd)*0.29,1.0);}");
            BitmapShader input=new BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("scene",input);
            shader.setFloatUniform("tex",(float)bitmap.getWidth(),(float)bitmap.getHeight());
            shader.setFloatUniform("dark",dark?1f:0f);
            paint.setShader(shader);
        }
        protected void onBoundsChange(Rect bounds){
            if(bounds.isEmpty())return;
            shader.setFloatUniform("size",(float)bounds.width(),(float)bounds.height());
            shader.setFloatUniform("radius",Math.min(radius,Math.min(bounds.width(),bounds.height())*.5f));
        }
        public void draw(Canvas c){
            Rect r=getBounds();
            if(r.isEmpty())return;
            int save=c.save();
            c.translate(r.left,r.top);
            c.drawRoundRect(0,0,r.width(),r.height(),radius,radius,paint);
            c.restoreToCount(save);
        }
        public void setAlpha(int a){paint.setAlpha(a);invalidateSelf();}
        public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
        public int getOpacity(){return -3;}
    }
}
