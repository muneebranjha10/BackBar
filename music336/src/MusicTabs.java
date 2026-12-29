import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import io.github.offlineglass.hook.*;
import io.github.offlineglass.hook.adapters.*;

import java.util.*;

@SuppressWarnings({"rawtypes","unchecked"})
public final class MusicTabs implements TargetAdapter {
 static final String KEY="youtube_music", PKG="com.google.android.apps.youtube.music";
 static final int RED=0xffff0033;
 static final List<String> LABELS=Collections.unmodifiableList(Arrays.asList("Home","Samples","Explore","Library"));
 public static List adapters(List input) {
    List list=SnapGlass.adapters(input);
    list.add(new MusicTabs());
    return list;
 }
 public static Map versions(Map input){
    Map all=LtTabsFix.versions(input);
    all.put(PKG,"9.51.51");
    return all;
 }
 public static List specs(List input) {
    List all=LtTabsFix.specs(input);
    all.add(new n83(KEY,PKG,"YouTube Music",s1.d,Collections.singleton(PKG+".activities.MusicActivity"),
      Collections.singleton("pivot_bar"),Collections.singleton("TabLayout"),new LinkedHashSet<>(LABELS),
      null,null,false,false,0,LABELS,null,Collections.emptyList(),RED,null,null,null,0x3fe17f00));
    return all;
 }
 public String getKey(){return KEY;}
 public Integer getAccentColor(){return RED;}
 private int id;
 public NavigationCandidate findNavigation(View root,n83 spec){
    if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())return null;
    if(root==null || !PKG.equals(root.getContext().getPackageName()))return null;
    if(id==0)id=root.getResources().getIdentifier("pivot_bar","id",PKG);
    if(id==0)return null;
    View v=root.findViewById(id);
    if(!(v instanceof ViewGroup))return null;
    ViewGroup nav=(ViewGroup)v;
    ViewGroup row=strip(nav);
    if(row!=null && !(nav.getBackground() instanceof Glass)) {
       Glass background=new Glass(nav,row);
       nav.setBackground(background);
       nav.addOnAttachStateChangeListener(background);
       nav.getViewTreeObserver().addOnPreDrawListener(background);
    }
    // A non-null candidate installs a touch host. This adapter only draws a background.
    return null;
 }
 public boolean getOwnsNavigationFinding(){return true;}
 public boolean acceptsNavigationSource(ViewGroup nav){return false;}
 public boolean getObserveWindowTouches(){return false;}
 public boolean getOwnsNavigationTap(){return false;}
 public boolean getLogNavigationHierarchy(){return false;}
 private static final ThreadLocal<int[]> POINT=new ThreadLocal<>();
 static ViewGroup strip(ViewGroup nav){
    if(nav==null || !nav.isAttachedToWindow() || !nav.isShown() || nav.getAlpha()<.05f ||
        nav.getChildCount()!=1 || !(nav.getChildAt(0) instanceof ViewGroup) ||
        !nav.getClass().getName().equals("com.google.android.material.tabs.TabLayout"))return null;
    try {
      if(!"pivot_bar".equals(nav.getResources().getResourceEntryName(nav.getId())))return null;
    }catch(android.content.res.Resources.NotFoundException missing){return null;}
    ViewGroup row=(ViewGroup)nav.getChildAt(0);
    int n=row.getChildCount();
    View root=nav.getRootView();
    int[] point=POINT.get();
    if(point==null){point=new int[2];POINT.set(point);}
    nav.getLocationInWindow(point);
    if(!MusicGeometry.valid(n,nav.getWidth(),nav.getHeight(),root.getWidth(),root.getHeight(),
        point[1],nav.getResources().getDisplayMetrics().density))return null;
    for(int i=0;i<n;i++){
        View tab=row.getChildAt(i);
        if(tab==null || !tab.isShown() || !tab.isClickable() || tab.getWidth()==0 || tab.getHeight()==0)return null;
    }
    return row;
 }
 static final class Glass extends Drawable implements ViewTreeObserver.OnPreDrawListener,View.OnAttachStateChangeListener {
    final ViewGroup nav, strip;
    final Drawable original;
    final float dp;
    final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF area=new RectF();
    Shader body,edge,lens;
    float fromX,toX,x,fromW,toW,w;
    long start;
    boolean initialized;
    Glass(ViewGroup nav,ViewGroup strip){
        this.nav=nav; this.strip=strip; original=nav.getBackground();
        dp=nav.getResources().getDisplayMetrics().density;
    }
    public boolean getPadding(Rect padding){
        if(original!=null)return original.getPadding(padding);
        return super.getPadding(padding);
    }
    public int getMinimumHeight(){return original==null?0:original.getMinimumHeight();}
    public int getMinimumWidth(){return original==null?0:original.getMinimumWidth();}
    public void onViewAttachedToWindow(View v){}
    public void onViewDetachedFromWindow(View v){remove();}
    void remove(){
        ViewTreeObserver tree=nav.getViewTreeObserver();
        if(tree.isAlive())tree.removeOnPreDrawListener(this);
        nav.removeOnAttachStateChangeListener(this);
        if(nav.getBackground()==this)nav.setBackground(original);
    }
    public boolean onPreDraw(){
        if(nav.getBackground()!=this || nav.getChildAt(0)!=strip){remove();return true;}
        if(!nav.isShown() || nav.getAlpha()==0)return true;
        int n=strip.getChildCount();
        View selected=null;
        if(n>=3 && n<=6)for(int i=0;i<n;i++){
           View t=strip.getChildAt(i);
           if(t!=null && t.getVisibility()==View.VISIBLE && (t.isSelected()||t.isActivated())){
               selected=t;break;
           }
        }
        if(selected==null || selected.getWidth()==0){
           if(initialized){initialized=false;invalidateSelf();}
           return true;
        }
        float center=strip.getX()+selected.getX()+selected.getWidth()*.5f-nav.getScrollX();
        float width=Math.max(1f,selected.getWidth()-12*dp);
        if(!initialized || Math.abs(center-toX)>.5f || Math.abs(width-toW)>.5f){
           boolean animate=initialized && android.animation.ValueAnimator.areAnimatorsEnabled();
           fromX=animate?x:center; fromW=animate?w:width;
           toX=center;toW=width;start=android.os.SystemClock.uptimeMillis();
           if(!animate){x=center;w=width;start-=220;}
           initialized=true;invalidateSelf();
        }
        return true;
    }
    protected void onBoundsChange(Rect r){
        super.onBoundsChange(r);
        float h=Math.max(1,r.height());
        body=new LinearGradient(0,0,0,h,new int[]{0xcf34363b,0xdf18191e,0xe3212225},null,Shader.TileMode.CLAMP);
        edge=new LinearGradient(0,0,0,h,new int[]{0x73ffffff,0x0cffffff,0x38ffffff},null,Shader.TileMode.CLAMP);
        lens=new LinearGradient(0,0,0,h,0x44ffffff,0x20ffffff,Shader.TileMode.CLAMP);
    }
    public void draw(Canvas c){
        Rect b=getBounds();
        if(b.width()<40*dp||b.height()<24*dp)return;
        float pad=3*dp;
        float bottom=Math.min(b.bottom,strip.getY()+strip.getHeight()+nav.getPaddingBottom());
        if(bottom<b.top+30*dp)bottom=b.bottom;
        float cy=(b.top+bottom)*.5f;
        float radius=(bottom-b.top)*.5f-pad;
        area.set(b.left+pad,cy-radius,b.right-pad,cy+radius);
        brush.setStyle(Paint.Style.FILL);brush.setShader(body);
        c.drawRoundRect(area,radius,radius,brush);
        brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(dp*.8f);brush.setShader(edge);
        c.drawRoundRect(area,radius,radius,brush);
        if(!initialized)return;
        float progress=Math.min(1f,(android.os.SystemClock.uptimeMillis()-start)/220f);
        float t=MusicGeometry.ease(progress);
        x=fromX+(toX-fromX)*t; w=fromW+(toW-fromW)*t;
        float half=w*.5f+Math.min(dp*8,Math.abs(toX-fromX)*.09f)*4*t*(1-t);
        float r=radius-3*dp;
        area.set(Math.max(b.left+6*dp,x-half),cy-r,Math.min(b.right-6*dp,x+half),cy+r);
        if(area.width()>0){
           brush.setStyle(Paint.Style.FILL);brush.setShader(lens);
           c.drawRoundRect(area,r,r,brush);
           brush.setStyle(Paint.Style.STROKE);brush.setShader(edge);
           c.drawRoundRect(area,r,r,brush);
        }
        if(progress<1)nav.postInvalidateOnAnimation();
    }
    public void setAlpha(int a){brush.setAlpha(a);invalidateSelf();}
    public void setColorFilter(ColorFilter f){brush.setColorFilter(f);invalidateSelf();}
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
 }
}
