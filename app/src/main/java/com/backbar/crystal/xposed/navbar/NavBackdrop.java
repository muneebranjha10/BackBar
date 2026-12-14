package com.backbar.crystal.xposed.navbar;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.ObjIntConsumer;

/** Cropped, in-memory backdrop for one indicator. Never captures secure layers. */
final class NavBackdrop {
    static final class Frame {
        final Bitmap bitmap;
        final Rect crop;
        final long time;
        Frame(Bitmap b,Rect r,long t){bitmap=b;crop=new Rect(r);time=t;}
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler worker;
    private Frame latest;
    private SurfaceControl lastSurface;
    private long requested,disabledUntil;
    private int token;
    private boolean pending;
    private Object listener;
    private boolean warned,reportedFrame;
    private final int[] xy=new int[2];
    private final Point size=new Point();
    private final Rect requestedCrop=new Rect();
    private java.lang.ref.WeakReference<View> cachedRoot;
    private Method rootMethod,surfaceMethod;
    private KeyguardManager keyguard;
    private PowerManager power;
    private CaptureApi api;
    private final class CaptureApi {
        final Constructor<?> builder,listener;
        final Method crop,scale,exclude,secure,protectedContent,build,capture;
        final Object wm;
        CaptureApi(String prefix)throws Exception {
            Class<?> b=lookup(prefix,"$CaptureArgs$Builder"),l=lookup(prefix,"$ScreenCaptureListener");
            builder=b.getDeclaredConstructor();builder.setAccessible(true);
            listener=l.getDeclaredConstructor(ObjIntConsumer.class);listener.setAccessible(true);
            crop=method(b,"setSourceCrop",Rect.class);scale=method(b,"setFrameScale",float.class);
            exclude=method(b,"setExcludeLayers",SurfaceControl[].class);
            secure=method(b,"setCaptureSecureLayers",boolean.class);
            protectedContent=optional(b,"setAllowProtected",boolean.class);
            build=method(b,"build");
            Method get=method(Class.forName("android.view.WindowManagerGlobal"),"getWindowManagerService");
            wm=get.invoke(null);
            Method found=null;
            for(Method m:wm.getClass().getMethods()){
                Class<?>[] a=m.getParameterTypes();
                if(m.getName().equals("captureDisplay")&&a.length==3&&a[0]==int.class&&a[1].isAssignableFrom(build.getReturnType())&&a[2].isAssignableFrom(l)){found=m;break;}
            }
            if(found==null)throw new NoSuchMethodException("captureDisplay");
            found.setAccessible(true);capture=found;
        }
    }
    private static Method method(Class<?> type,String name,Class<?>... args)throws NoSuchMethodException{
        for(Class<?> c=type;c!=null;c=c.getSuperclass())try{Method m=c.getDeclaredMethod(name,args);m.setAccessible(true);return m;}catch(NoSuchMethodException ignored){}
        Method m=type.getMethod(name,args);m.setAccessible(true);return m;
    }
    private static Method optional(Class<?> type,String name,Class<?>... args){try{return method(type,name,args);}catch(Throwable e){return null;}}
    private CaptureApi captureApi()throws Exception{
        if(api!=null)return api;
        Exception error=null;
        for(String prefix:new String[]{"android.window.ScreenCaptureInternal","android.window.ScreenCapture"}){
            try{api=new CaptureApi(prefix);return api;}catch(Exception e){error=e;}
        }
        throw error==null?new IllegalStateException("Capture API unavailable"):error;
    }

    void clear(){
        latest=null;lastSurface=null;pending=false;listener=null;token++;
    }
    private static Object invoke(Object target,String name,Class<?>[] types,Object... args)throws Exception{
        return method(target.getClass(),name,types).invoke(target,args);
    }
    private static Object noArgs(Object target,String name)throws Exception{
        return invoke(target,name,new Class<?>[0]);
    }
    private static Class<?> lookup(String prefix,String suffix)throws ClassNotFoundException{
        return Class.forName(prefix+suffix);
    }
    @SuppressWarnings("deprecation")
    Frame request(View owner,RectF local,PillConfig cfg){
        if(owner==null||!owner.isAttachedToWindow()||!owner.isShown()||owner.getDisplay()==null
                ||owner.getDisplay().getDisplayId()!=0||!cfg.glass()){if(latest!=null||pending)clear();return null;}
        Context ctx=owner.getContext();
        if(keyguard==null)keyguard=ctx.getSystemService(KeyguardManager.class);
        if(power==null)power=ctx.getSystemService(PowerManager.class);
        if(keyguard==null||keyguard.isKeyguardLocked()||power==null||!power.isInteractive()){
            if(latest!=null||pending)clear();
            return null;
        }
        long now=SystemClock.uptimeMillis();
        if(now<disabledUntil)return null;
        owner.getLocationOnScreen(xy);
        owner.getDisplay().getRealSize(size);
        int pad=Math.max(24,cfg.range("blur",0,30)*2+16);
        Rect crop=requestedCrop;
        crop.set(Math.max(0,(int)Math.floor(local.left+xy[0])-pad),
            Math.max(0,(int)Math.floor(local.top+xy[1])-pad),
            Math.min(size.x,(int)Math.ceil(local.right+xy[0])+pad),
            Math.min(size.y,(int)Math.ceil(local.bottom+xy[1])+pad));
        if(crop.isEmpty()||crop.width()>1600||crop.height()>240){if(latest!=null||pending)clear();return null;}
        // Do not sample another window or the nav bar itself. Refuse capture if exclusion is unavailable.
        SurfaceControl surface;
        try{
            View rootView=owner.getRootView();
            if(cachedRoot==null||cachedRoot.get()!=rootView||lastSurface==null||!lastSurface.isValid()){
                if(rootMethod==null)rootMethod=method(View.class,"getViewRootImpl");
                Object root=rootMethod.invoke(rootView);
                if(root==null)return null;
                if(surfaceMethod==null)surfaceMethod=method(root.getClass(),"getSurfaceControl");
                surface=(SurfaceControl)surfaceMethod.invoke(root);
                cachedRoot=new java.lang.ref.WeakReference<>(rootView);
            }else surface=lastSurface;
            if(surface==null||!surface.isValid())return null;
        }catch(Throwable e){fail(e);return null;}
        if(lastSurface!=null&&!lastSurface.equals(surface))clear();
        lastSurface=surface;
        if(pending&&now-requested>750){clear();lastSurface=surface;disabledUntil=now+1000;return null;}
        if(!pending&&now-requested>=1000/cfg.range("glassFps",15,60)){
            if(worker==null){
                HandlerThread t=new HandlerThread("NavBarBackdrop");t.start();worker=new Handler(t.getLooper());
            }
            requested=now;pending=true;
            int id=++token;
            Rect immutableCrop=new Rect(crop);
            SurfaceControl target=surface;
            worker.post(()->capture(id,immutableCrop,target));
        }
        Frame f=latest;
        return f!=null&&now-f.time<=180&&f.crop.contains(Math.round(local.left+xy[0]),Math.round(local.top+xy[1]),Math.round(local.right+xy[0]),Math.round(local.bottom+xy[1]))?f:null;
    }
    private void fail(Throwable e){
        clear();disabledUntil=SystemClock.uptimeMillis()+5000;
        if(!warned){warned=true;Log.w("S23NavBar","Glass backdrop unavailable; using iOS fallback",e);}
    }
    private void capture(int id,Rect crop,SurfaceControl surface){
        try{
            CaptureApi adapter=captureApi();
            Object args=adapter.builder.newInstance();
            adapter.crop.invoke(args,crop);
            adapter.scale.invoke(args,0.5f);
            adapter.exclude.invoke(args,(Object)new SurfaceControl[]{surface});
            adapter.secure.invoke(args,false);
            if(adapter.protectedContent!=null)adapter.protectedContent.invoke(args,false);
            Object built=adapter.build.invoke(args);
            ObjIntConsumer<Object> callback=(buffer,status)->{
                Bitmap bitmap=null;
                HardwareBuffer hw=null;
                try{
                    if(buffer!=null){
                        hw=(HardwareBuffer)noArgs(buffer,"getHardwareBuffer");
                        boolean secure=false;
                        try{secure=Boolean.TRUE.equals(noArgs(buffer,"containsSecureLayers"));}catch(NoSuchMethodException ignored){}
                        if(status==0&&!secure)bitmap=(Bitmap)noArgs(buffer,"asBitmap");
                    }
                }catch(Throwable ignored){}finally{if(hw!=null)hw.close();}
                Bitmap result=bitmap;
                main.post(()->{
                    if(id!=token)return;
                    pending=false;listener=null;
                    latest=result==null?null:new Frame(result,crop,SystemClock.uptimeMillis());
                    if(result==null)disabledUntil=SystemClock.uptimeMillis()+1000;
                    else if(!reportedFrame){reportedFrame=true;Log.i("S23NavBar","Live backdrop active: "+result.getWidth()+"x"+result.getHeight());}
                });
            };
            Object localListener=adapter.listener.newInstance(callback);
            main.post(()->{if(id==token&&pending)listener=localListener;});
            adapter.capture.invoke(adapter.wm,0,built,localListener);
        }catch(Throwable e){main.post(()->{if(id==token)fail(e);});}
    }
}
