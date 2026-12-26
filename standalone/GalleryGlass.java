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
public final class GalleryGlass {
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

    private static final String HOST="com.samsung.android.gallery.widget.bottom.BottomTabLayout";
    private static final class Methods {
        final java.lang.reflect.Method selected,count,menu;
        Methods(Class<?> type)throws ReflectiveOperationException {
            selected=type.getMethod("getSelectedTabPosition");
            count=type.getMethod("getTabCount");
            menu=type.getMethod("getMenuTabView");
        }
    }
    private static Methods cached;
    private static Methods methods(View host)throws ReflectiveOperationException {
        if(cached==null || !cached.menu.getDeclaringClass().isInstance(host))
            cached=new Methods(host.getClass());
        return cached;
    }

    // Called from GlassHostLayout on the UI thread. Return null to keep its
    // existing state resolver for unrelated apps and incomplete layouts.
    public static Integer selected(ViewGroup row,int slots) {
        if(row==null || !(row.getParent() instanceof ViewGroup))return null;
        ViewGroup host=(ViewGroup)row.getParent();
        if(!HOST.equals(host.getClass().getName()) || 
           slots<3 || slots>5 || row.getChildCount()!=slots || !host.isShown())return null;
        try {
            Methods m=methods(host);
            if(((Integer)m.count.invoke(host))!=slots)return null;
            int index=(Integer)m.selected.invoke(host);
            if(index<0 || index>=slots)return null;
            View current=row.getChildAt(index);
            if(inside((View)m.menu.invoke(host),current))return null;
            float cx=current.getX()+current.getWidth()*.5f;
            int visual=0;
            for(int i=0;i<slots;i++){
                View v=row.getChildAt(i);
                if(v.getWidth()<=0 || v.getVisibility()!=View.VISIBLE)return null;
                float x=v.getX()+v.getWidth()*.5f;
                if(i!=index && x==cx)return null;
                if(x<cx)visual++;
            }
            return visual;
        }catch(ReflectiveOperationException | RuntimeException ignored){return null;}
    }

    static boolean select(ViewGroup row,View tab) {
        if(!(row.getParent() instanceof ViewGroup))return false;
        ViewGroup host=(ViewGroup)row.getParent();
        if(!host.isShown() || !host.isEnabled() || 
           !tab.isShown() || !tab.isEnabled() || !tab.isAttachedToWindow())return false;
        boolean menu;
        try {
            Methods m=methods(host);
            if(((Integer)m.count.invoke(host))!=row.getChildCount())return false;
            View menuView=(View)m.menu.invoke(host);
            menu=menuView==null?NativeTabs.menuLabel(tab,4):inside(menuView,tab);
        }catch(ReflectiveOperationException | RuntimeException ignored){
            menu=NativeTabs.menuLabel(tab,4);
        }
        // Follow SamsungTabs.select: issue one click, let Samsung's page state win.
        View target=NativeTabs.action(tab,4);
        if(target==null || !target.isAttachedToWindow() || !target.isShown())return false;
        boolean handled=target.performClick();
        if(menu)watch(host);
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
                        if(root==decor || root.getDisplay()==null || decor.getDisplay()==null || root.getDisplay().getDisplayId()!=decor.getDisplay().getDisplayId() || !root.isShown() || !PKG.equals(root.getContext().getPackageName()))continue;
                        View list=id(root,"bottom_menu_list_view");
                        if(list==null || !list.isShown())continue;
                        View panel=id(root,"parentPanel");
                        if(panel==null)panel=id(root,"bottom_menu_container");
                        if(panel==null || !inside(list,panel) || panel.getWidth()==0 || panel.getHeight()==0)continue;
                        new Capture(w,decor,panel).start();
                        return;
                    }
                    if(++attempts<12)decor.postDelayed(this,40);
                }catch(RuntimeException ignored){ /* Keep Samsung's original dialog. */ }
            }
        });
    }

    // Only resample when the activity draws or the sheet moves. No disk cache.
    private static final class Capture implements Runnable, ViewTreeObserver.OnDrawListener,
            View.OnAttachStateChangeListener, PixelCopy.OnPixelCopyFinishedListener {
        final Window window;
        final View decor,panel;
        final Handler handler=new Handler(Looper.getMainLooper());
        final int[] origin=new int[2],pos=new int[2];
        final Rect area=new Rect(),check=new Rect();
        final Drawable original;
        final ViewTreeObserver observer;
        Bitmap next,shown;
        Surface glass;
        boolean stopped,pending,busy,dirty;
        int failures;
        long last;
        Capture(Window w,View d,View p){
            window=w;decor=d;panel=p;original=p.getBackground();observer=d.getViewTreeObserver();
        }
        void start(){
            if(original instanceof Surface || !panel.isAttachedToWindow() || !observer.isAlive())return;
            observer.addOnDrawListener(this);
            panel.addOnAttachStateChangeListener(this);
            decor.addOnAttachStateChangeListener(this);
            queue(40);
        }
        public void onViewAttachedToWindow(View v){}
        public void onViewDetachedFromWindow(View v){stop();}
        void background(Drawable d){
            int l=panel.getPaddingLeft(),t=panel.getPaddingTop(),r=panel.getPaddingRight(),b=panel.getPaddingBottom();
            panel.setBackground(d);
            panel.setPadding(l,t,r,b);
        }
        void stop(){
            if(stopped)return;
            stopped=true;
            handler.removeCallbacks(this);
            if(observer.isAlive())observer.removeOnDrawListener(this);
            panel.removeOnAttachStateChangeListener(this);
            decor.removeOnAttachStateChangeListener(this);
            if(glass!=null && panel.getBackground()==glass)background(original);
        }
        boolean valid(){
            return !stopped && decor.isAttachedToWindow() && panel.isAttachedToWindow() &&
                panel.isShown() && decor.isShown() && panel.getBackground()==(glass==null?original:glass) &&
                (window.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)==0;
        }
        boolean bounds(Rect r){
            decor.getLocationOnScreen(origin);panel.getLocationOnScreen(pos);
            int x=pos[0]-origin[0],y=pos[1]-origin[1];
            r.set(x,y,x+panel.getWidth(),y+panel.getHeight());
            return x>=0 && y>=0 && r.right<=decor.getWidth() && r.bottom<=decor.getHeight()
                && r.width()>=64 && r.height()>=64;
        }
        public void onDraw(){dirty=true;queue(0);}
        void queue(long delay){
            if(stopped || busy || pending)return;
            pending=true;
            handler.postDelayed(this,Math.max(delay,last+50-android.os.SystemClock.uptimeMillis()));
        }
        void retry(){
            busy=false;
            if(++failures>=12)stop();else queue(Math.min(320,40*failures));
        }
        public void run(){
            pending=false;
            try{
                if(!valid()){stop();return;}
                if(!bounds(check)){retry();return;}
                if(!dirty && shown!=null && area.equals(check) && failures==0){queue(150);return;}
                area.set(check);dirty=false;
                int w=area.width()/8,h=area.height()/8;
                if(next==null || next.getWidth()!=w || next.getHeight()!=h)
                    next=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                last=android.os.SystemClock.uptimeMillis();busy=true;
                PixelCopy.request(window,new Rect(area),next,this,handler);
            }catch(RuntimeException e){retry();}
        }
        public void onPixelCopyFinished(int result){
            busy=false;
            try{
                if(!valid()){stop();return;}
                if(result!=PixelCopy.SUCCESS || !bounds(check) || !check.equals(area)){retry();return;}
                boolean dark=(panel.getResources().getConfiguration().uiMode&48)==32;
                if(glass==null){
                    glass=new Surface(next,dark,panel.getResources().getDisplayMetrics().density);
                    background(glass);
                }else glass.update(next,dark);
                Bitmap spare=shown;shown=next;next=spare;failures=0;
                queue(dirty?0:100);
            }catch(RuntimeException e){stop();}
        }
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
                "float2 n=max(q,0.0);"+
                "float2 normal=sign(p-h)*(length(n)>0.001?n/length(n):(q.x>q.y?float2(1,0):float2(0,1)));"+
                "float2 uv=(p-normal*rim*rim*radius*0.25)*tex/size;"+
                "float2 dx=float2(1.25,0);float2 dy=dx.yx;"+
                "half3 c=scene.eval(uv).rgb*0.25;"+
                "c+=(scene.eval(uv+dx).rgb+scene.eval(uv-dx).rgb+scene.eval(uv+dy).rgb+scene.eval(uv-dy).rgb)*0.125;"+
                "c+=(scene.eval(uv+dx+dy).rgb+scene.eval(uv-dx-dy).rgb+scene.eval(uv+dx-dy).rgb+scene.eval(uv-dx+dy).rgb)*0.0625;"+
                "half3 tint=mix(half3(0.98,0.99,1.0),half3(0.065,0.075,0.09),dark);"+
                "float light=0.5+0.5*dot(normal,float2(-0.45,-0.89));"+
                "float edge=smoothstep(-max(1.5,radius*0.035),0.0,sd);"+
                "return half4(mix(c,tint,0.55)+rim*0.048+edge*(0.1+light*0.26),1.0);}");
            update(bitmap,dark);
        }
        void update(Bitmap bitmap,boolean dark){
            BitmapShader input=new BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("scene",input);
            shader.setFloatUniform("tex",(float)bitmap.getWidth(),(float)bitmap.getHeight());
            shader.setFloatUniform("dark",dark?1f:0f);
            paint.setShader(shader);invalidateSelf();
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
