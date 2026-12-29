import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.Log;
import android.view.*;
import android.widget.*;
import io.github.offlineglass.hook.*;
import io.github.offlineglass.hook.adapters.*;
import io.github.offlineglass.hook.adapters.youtube.*;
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
    static final YouTubeAdapter YT=YouTubeAdapter.INSTANCE;
    public NavigationCandidate findNavigation(View root,n83 spec){
        if(root==null || Looper.myLooper()!=Looper.getMainLooper() ||
           !PKG.equals(root.getContext().getPackageName()))return null;
        if(id==0)id=root.getResources().getIdentifier("pivot_bar","id",PKG);
        View target=id==0?null:root.findViewById(id);
        if(!(target instanceof ViewGroup))return null;
        ViewGroup nav=(ViewGroup)target;
        ViewGroup row=strip(nav);
        if(row==null)return null;
        return new NavigationCandidate(nav,row.getChildCount(),1000);
    }
    static int imeBottom(View v){
        WindowInsets wi=v.getRootWindowInsets();
        return wi==null?0:wi.getInsets(WindowInsets.Type.ime()).bottom;
    }
    static boolean editing(View v) {
        WindowInsets wi=v.getRootWindowInsets();
        View focus=v.getRootView().findFocus();
        return (wi!=null && wi.isVisible(WindowInsets.Type.ime())) ||
               (focus!=null && focus.onCheckIsTextEditor());
    }
    static final ThreadLocal<int[]> POINT=new ThreadLocal<>();
    static ViewGroup strip(ViewGroup nav){
        if(nav==null || !nav.isAttachedToWindow() || !nav.isShown() || nav.getAlpha()<.05f ||
           nav.getChildCount()!=1 || !(nav.getChildAt(0) instanceof ViewGroup))return null;
        try{
            if(!"pivot_bar".equals(nav.getResources().getResourceEntryName(nav.getId())))return null;
        }catch(android.content.res.Resources.NotFoundException missing){return null;}
        ViewGroup row=(ViewGroup)nav.getChildAt(0);
        int n=row.getChildCount();
        View root=nav.getRootView();
        int[] pt=POINT.get();
        if(pt==null){pt=new int[2];POINT.set(pt);}
        nav.getLocationInWindow(pt);
        // Some windows resize the app for the IME, others leave pivot_bar at the old bottom.
        if(!row.isShown() || !MusicGeometry.validWindow(n,nav.getWidth(),nav.getHeight(),root.getWidth(),
               root.getHeight(),pt[1],nav.getResources().getDisplayMetrics().density,imeBottom(nav)))return null;
        for(int i=0;i<n;i++){
            View tab=row.getChildAt(i);
            if(!(tab instanceof ViewGroup) || !tab.isShown() || !tab.isClickable() ||
                tab.getWidth()==0 || tab.getHeight()==0)return null;
        }
        return row;
    }
    public boolean acceptsNavigationSource(ViewGroup nav){return strip(nav)!=null;}
    public Integer estimateSlotCount(ViewGroup nav,n83 spec){
        ViewGroup row=strip(nav);return row==null?null:row.getChildCount();
    }
    public boolean getOwnsNavigationFinding(){return true;}
    public boolean getOwnsNavigationTap(){return true;}
    public boolean getOwnsNavigationDrawing(){return true;}
    public boolean getManagesNavigationSourceAppearance(){return true;}
    public boolean getKeepNavigationSourceVisible(){return true;}
    public boolean getPreserveNativeParentBackground(){return true;}
    public boolean getPreserveNativeSourceMetrics(){return true;}
    public boolean getRecheckNavigationBindingOnLayout(){return true;}
    public boolean getRefreshHostGeometryOnRebind(){return true;}
    public boolean getRefreshOpticsOnBarShow(){return true;}
    public boolean getTrackSourceDrawableIdentity(){return true;}
    public boolean getObserveWindowTouches(){return false;}
    public boolean getLiquidMotionEnabled(){return true;}
    public boolean getCommitSelectionAfterTap(){return true;}
    public Boolean getNativeSelectionReliable(){return Boolean.TRUE;}
    public List getGlasmioTabLabels(){return LABELS;}
    public boolean getLogNavigationHierarchy(){return false;}
    // Use the video app's optical pipeline but never bind its video, Shorts or publish controls.
    public boolean getDrawsNavigationInOptics(){return YT.getDrawsNavigationInOptics();}
    public boolean getUsesNavigationOpticalMix(){return YT.getUsesNavigationOpticalMix();}
    public boolean getSuppressPlatformElevation(){return YT.getSuppressPlatformElevation();}
    public boolean getGlasmioLabelInlineActions(){return YT.getGlasmioLabelInlineActions();}
    public boolean getSkipNavigationSnapshot(){return YT.getSkipNavigationSnapshot();}
    public boolean getKeepsBackdropDuringTapTransition(){return YT.getKeepsBackdropDuringTapTransition();}
    public boolean getUsesContentDarkMode(){return YT.getUsesContentDarkMode();}
    public boolean getUsesOpticalSurfacePipeline(){return YT.getUsesOpticalSurfacePipeline();}
    public boolean getUsesDirectOpticalBackdropMode(){return YT.getUsesDirectOpticalBackdropMode();}
    public boolean getUsesContentAlignedOpticalSurface(){return YT.getUsesContentAlignedOpticalSurface();}
    public boolean getOwnsOpticalSurfaceLayout(){return YT.getOwnsOpticalSurfaceLayout();}
    public boolean getKeepsOpticalSurfaceDuringBarAnimation(){return YT.getKeepsOpticalSurfaceDuringBarAnimation();}
    public boolean getDeferOpticalRenderDuringBarAnimation(){return YT.getDeferOpticalRenderDuringBarAnimation();}
    public boolean getForegroundNavigationOverSelection(){return YT.getForegroundNavigationOverSelection();}
    public boolean getForegroundUsesRenderedSelectionOutline(){return YT.getForegroundUsesRenderedSelectionOutline();}
    public boolean getForegroundRequiresSubmittedIndicatorArtwork(){return YT.getForegroundRequiresSubmittedIndicatorArtwork();}
    public boolean getAllowsSystemBackgroundBlur(){return YT.getAllowsSystemBackgroundBlur();}
    public boolean getOpticalSurfaceFollowsBarTransform(){return YT.getOpticalSurfaceFollowsBarTransform();}
    public boolean getNativeNavigationDrawsInSourceSpace(){return YT.getNativeNavigationDrawsInSourceSpace();}
    public boolean getHasPerFrameScene(){return YT.getHasPerFrameScene();}
    public OpticalCaptureGeometry opticalCaptureGeometry(int a,int b,int c,int d,int e,int f,int g){
        return YT.opticalCaptureGeometry(a,b,c,d,e,f,g);
    }
    public OpticalSurfaceLayout opticalSurfaceLayout(int a,int b,int c,int d,int e,int f,int g){
        return YT.opticalSurfaceLayout(a,b,c,d,e,f,g);
    }
    public AppNavigationState createNavigationState(Context context){return new State(null);}
    public AppNavigationState createNavigationState(Context context,GlassHostLayout host){return new State(host);}

    static final class Label implements abi.jk0 {
        public Object invoke(Object name){return name;}
    }

    public static final class State implements AppNavigationState, ViewTreeObserver.OnPreDrawListener {
        final GlassHostLayout host;
        final YouTubeTabsRenderer renderer=new YouTubeTabsRenderer();
        final Label label=new Label();
        final ArrayList<String> names=new ArrayList<>();
        final ViewGroup[] tabs=new ViewGroup[5];
        final ImageView[] icons=new ImageView[5];
        final TextView[] texts=new TextView[5];
        final Rect visible=new Rect();
        final Rect hostBounds=new Rect();
        final Paint fallback=new Paint(Paint.ANTI_ALIAS_FLAG);
        ViewGroup source,row;
        YouTubePivotBinding binding;
        Drawable background;
        float rowAlpha, elevation;
        boolean hidden;
        ViewTreeObserver watching;
        final int[] location=new int[2];
        int lift;
        float lastTranslation;
        // Only retain a live, already-bound Music row inside this same activity.
        // Never keep a detached target or send a synthetic touch into search.
        boolean searchRow(){
            if(binding==null || host==null || source==null || row==null ||
               !source.isAttachedToWindow() || !row.isAttachedToWindow() ||
               source.getRootView()!=((View)host).getRootView() ||
               host.getNavigationSource$app()!=source || !editing(source) ||
               row.getParent()!=source || row.getChildCount()!=count)return false;
            for(int i=0;i<count;i++){
                View tab=tabs[i];
                if(row.getChildAt(i)!=tab || !tab.isAttachedToWindow() || !tab.isClickable())return false;
            }
            return true;
        }
        public boolean retainNavigationWhenNativeRowHidden(int selected){return searchRow();}
        public boolean retainNavigationWithoutNativeSource(int selected){return false;}

        void setLift(int offset){
            if(host==null)return;
            View bar=host;
            float current=bar.getTranslationY();
            // The common renderer may replace its translation during transitions.
            float base=MusicGeometry.baseTranslation(current,lastTranslation,lift);
            float next=base-offset;
            if(current!=next)bar.setTranslationY(next);
            lastTranslation=next;
            lift=offset;
        }
        void placeForKeyboard(){
            if(host==null || source==null || host.getNavigationSource$app()!=source ||
               !source.isAttachedToWindow() || !host.isShown()){setLift(0);return;}
            View bar=host;
            int inset=imeBottom(bar);
            if(inset<=0){setLift(0);return;}
            bar.getLocationInWindow(location);
            int applied=MusicGeometry.ownsOffset(bar.getTranslationY(),lastTranslation,lift)?lift:0;
            int top=location[1]+applied;
            int keyboardTop=bar.getRootView().getHeight()-inset;
            setLift(MusicGeometry.liftForKeyboard(top,bar.getHeight(),keyboardTop,
                bar.getResources().getDisplayMetrics().density));
        }
        public boolean onPreDraw(){
            placeForKeyboard();
            if(hidden && (source==null || host==null || host.getNavigationSource$app()!=source ||
                (strip(source)!=row && !searchRow()) || !available() || !usableHost()))restore();
            return true;
        }
        int count;
        long nextCheck;
        State(GlassHostLayout h){host=h;}
        void readCell(View cell,int index,int depth){
            if(depth>6 || cell.getVisibility()==View.GONE)return;
            if(cell instanceof ImageView){
                ImageView img=(ImageView)cell;
                if(img.getDrawable()!=null && (icons[index]==null || img.getWidth()>icons[index].getWidth()))icons[index]=img;
            }else if(cell instanceof TextView && ((TextView)cell).length()>0 && texts[index]==null){
                texts[index]=(TextView)cell;
            }else if(cell instanceof ViewGroup){
                ViewGroup v=(ViewGroup)cell;
                for(int i=0;i<v.getChildCount();i++)readCell(v.getChildAt(i),index,depth+1);
            }
        }
        void stopWatching(){
            setLift(0);
            if(watching!=null){
                if(watching.isAlive())watching.removeOnPreDrawListener(this);
                watching=null;
            }
        }
        void restore(){
            if(!hidden)return;
            hidden=false;
            if(row.getAlpha()==0f)row.setAlpha(rowAlpha);
            if(source.getBackground()==null && background!=null)source.setBackground(background);
            if(source.getElevation()==0f && elevation!=0f)source.setElevation(elevation);
            background=null;
        }
        void reset(){
            stopWatching();restore();renderer.clear();names.clear();
            Arrays.fill(tabs,null);Arrays.fill(icons,null);Arrays.fill(texts,null);
            source=row=null;binding=null;count=0;nextCheck=0;
        }
        boolean bind(ViewGroup nav){
            ViewGroup cells=strip(nav);
            if(cells==null && nav==source && searchRow())return true;
            if(cells==null){if(source!=null)reset();return false;}
            int n=cells.getChildCount();
            boolean changed=source!=nav || cells!=row || n!=count;
            for(int i=0;!changed && i<n;i++)changed=tabs[i]!=cells.getChildAt(i);
            long now=android.os.SystemClock.uptimeMillis();
            if(!changed && now>=nextCheck){
                nextCheck=now+300;
                for(int i=0;i<n;i++){
                    if(!icons[i].isAttachedToWindow() || icons[i].getDrawable()==null ||
                       (texts[i]!=null && (!texts[i].isAttachedToWindow() || !names.get(i).equals(texts[i].getText().toString().trim())))){
                        changed=true;break;
                    }
                }
            }
            if(!changed)return true;
            reset();
            source=nav;row=cells;count=n;
            ArrayList<YouTubePivotBinding.Entry> entries=new ArrayList<>();
            for(int i=0;i<count;i++){
                ViewGroup tab=tabs[i]=(ViewGroup)row.getChildAt(i);
                readCell(tab,i,0);
                if(icons[i]==null){reset();return false;}
                CharSequence title=texts[i]==null?tab.getContentDescription():texts[i].getText();
                String s=title==null?"":title.toString().trim();
                if(s.isEmpty() && i<LABELS.size())s=LABELS.get(i);
                names.add(s);
                entries.add(new YouTubePivotBinding.Entry(i,tab,icons[i],s,texts[i]));
            }
            binding=new YouTubePivotBinding(nav,row,entries,null);
            if(host!=null){
                ViewTreeObserver observer=nav.getViewTreeObserver();
                if(observer.isAlive()){
                    watching=observer;
                    observer.addOnPreDrawListener(this);
                    ((View)host).postInvalidateOnAnimation();
                }
            }
            nextCheck=now+300;
            Log.i("LiquidTabMusic","Connected YouTube renderer to "+count+" Music tabs");
            return true;
        }
        boolean available(){
            if(binding==null)return false;
            if(searchRow())return true;
            if(!source.getGlobalVisibleRect(visible) ||
               visible.height()<source.getHeight()*.55f || visible.width()<source.getWidth()*.75f)return false;
            for(ViewParent p=source.getParent();p instanceof View;p=p.getParent())if(((View)p).getAlpha()<.05f)return false;
            return true;
        }
        boolean ready(){
            boolean ok=host!=null && bind(host.getNavigationSource$app()) && available();
            if(!ok)restore();
            return ok;
        }
        public void prepare(ViewGroup v,nk0 cb){bind(v);}
        public boolean getReadyForDrawing(){return ready();}
        public boolean drawsNavigationContent(){return ready();}
        public Boolean hostPageAllowsNavigation(GlassHostLayout h,View v){
            ViewGroup nav=h.getNavigationSource$app();
            if(nav==null){restore();return null;}
            boolean ok=bind(nav)&&available();if(!ok)restore();return ok;
        }
        boolean usableHost(){
            if(host==null || !host.isShown() || !host.hasWindowFocus() ||
                !host.getGlobalVisibleRect(hostBounds))return false;
            float dp=host.getResources().getDisplayMetrics().density;
            if(searchRow()){
                View bar=host;
                bar.getLocationInWindow(location);
                int bottom=bar.getRootView().getHeight()-imeBottom(bar);
                return MusicGeometry.searchHost(host.getAlpha(),bar.getHeight(),hostBounds.height(),
                    dp,location[1],bottom);
            }
            return MusicGeometry.usable(host.getAlpha(),host.getHeight(),hostBounds.height(),dp,
                   visible.top,visible.bottom,hostBounds.top,hostBounds.bottom);
        }
        public boolean allowsHostTouch(){
            if(!ready() || !usableHost()){restore();return false;}
            return true;
        }
        public Boolean interceptNavigationTouch(View v,MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN && (!allowsHostTouch() ||
                !MusicGeometry.inside(e.getX(),e.getY(),v.getWidth(),v.getHeight())))return Boolean.FALSE;
            return null;
        }
        public boolean beforeHostDraw(View view,ViewGroup nav){
            if(!bind(nav) || !available()){restore();return false;}
            return true;
        }
        void conceal(){
            if(!usableHost()){restore();return;}
            if(hidden)return;
            if(watching==null || !watching.isAlive())return;
            background=source.getBackground();elevation=source.getElevation();rowAlpha=row.getAlpha();
            hidden=true;
            if(background!=null)source.setBackground(null);
            if(elevation!=0f)source.setElevation(0);
            row.setAlpha(0);
        }
        public void suppressNativeChrome(ViewGroup nav){if(nav!=source || !available())restore();}
        public Boolean suppressRedrawnSource(){return Boolean.FALSE;}
        public void onHostDetached(){reset();}
        public void dispose(){reset();}
        public void onHostFocusLost(){restore();}
        public void onHostWindowFocusChanged(boolean focused){
            if(!focused)restore();
            else if(host!=null) ((View)host).postInvalidateOnAnimation();
        }
        public List getGlasmioTabLabels(){return names.isEmpty()?LABELS:new ArrayList<>(names);}
        public Integer resolveSelectedIndex(ViewGroup nav,int n){
            if(!bind(nav) || n!=count)return null;
            for(int i=0;i<n;i++)if(tabs[i].isSelected())return i;
            for(int i=0;i<n;i++)if(tabs[i].isActivated())return i;
            return null;
        }
        public boolean performTap(View h,ViewGroup nav,int i,int n){
            if(host==null || host.getNavigationSource$app()!=nav || !allowsHostTouch() ||
               !MusicGeometry.canTap(i,n,count))return false;
            View target=tabs[i];
            return target.isAttachedToWindow() && target.isEnabled() && (target.isShown() || searchRow())
                && target.isClickable() && target.performClick();
        }
        void layer(Canvas c,Path clip,boolean active,float alpha,abi.yj0 body){
            int save=c.save();
            try{
                if(active)c.clipPath(clip);else c.clipOutPath(clip);
                renderer.setOpticalSelected(active);
                if(alpha<.999f)c.saveLayerAlpha(0,0,host.getWidth(),host.getHeight(),Math.round(alpha*255));
                body.invoke();
            }finally{renderer.setOpticalSelected(null);c.restoreToCount(save);}
        }
        public boolean drawForeground(Canvas c,AdapterNavigationFrame f,Path clip,abi.yj0 body){
            if(!ready())return false;
            float mix=f.getNavigationOpticalMix();
            if(mix<=0 || clip.isEmpty() || !host.getAdapterNavigationAnimationRunning$app())body.invoke();
            else {
                layer(c,clip,false,1f,body);
                if(mix<1f)layer(c,clip,true,1f-mix,body);
            }
            return true;
        }
        boolean paint(Canvas c,int index,float x,float y,float scale,Boolean selected,boolean dark,
                      boolean iconOnly,float labelAmount,Integer accent,float width){
            if(renderer.drawSlot(c,binding,index,x,y,scale,host.getConfig$app(),selected,dark,iconOnly,label,
                labelAmount,accent))return true;
            // A custom drawable with no ConstantState cannot be copied by YouTube.
            // Draw its own ImageView at the slot, without touching its tint or bounds.
            ImageView icon=icons[index];
            if(icon.getWidth()<1 || icon.getHeight()<1)return false;
            float dp=host.getResources().getDisplayMetrics().density;
            float px=Math.min(26*dp*scale,width*.65f);
            float textPx=11*dp;
            float show=iconOnly?0f:labelAmount;
            int save=c.save();
            try{
                c.translate(x,y-show*textPx*.6f);
                float factor=px/Math.max(icon.getWidth(),icon.getHeight());
                c.scale(factor,factor);c.translate(-icon.getWidth()/2f,-icon.getHeight()/2f);
                icon.draw(c);
            }finally{c.restoreToCount(save);}
            if(show>0){
                fallback.setTextSize(textPx);fallback.setTextAlign(Paint.Align.CENTER);
                fallback.setColor(accent!=null?accent:dark?Color.WHITE:Color.BLACK);
                fallback.setAlpha(Math.round(255*show));
                c.drawText(names.get(index),x,y+px*.5f+textPx*.47f,fallback);
            }
            return true;
        }
        public void draw(Canvas c,AdapterNavigationFrame f){
            if(!ready()){restore();return;}
            float w=f.getArtworkSlotWidth(),y=f.getHeight()*.5f;
            if(w<=0 || y<=0){restore();return;}
            List<Integer> active=f.getEnabledIndices();
            boolean optics=host.getDrawingNavigationForIndicatorOptics$app();
            boolean drawn=false;
            for(int p=0;p<active.size();p++){
                int i=active.get(p);
                if(!MusicGeometry.canTap(i,count,count))continue;
                float x=MusicGeometry.center(p,w,f.getDensity());
                Boolean selected=renderer.getOpticalSelected();
                if(f.getGlasmio())selected=optics;
                else if(selected==null && optics)selected=f.getFeedCollapseActive()?i==f.getSelectedIndex():
                    host.isNavigationSlotInsideIndicator$app(x,y);
                Integer accent=f.getGlasmio() && Boolean.TRUE.equals(selected)?f.getAccentColor():null;
                float amount=f.getIconOnly()?0:f.labelFraction(i);
                int save=f.getFeedCollapseActive()?f.beginFeedArtwork(c,p,i,x):0;
                if(save<0)continue;
                try{
                    drawn|=paint(c,i,x,y,f.getIconScale()*f.getExtraScale(),selected,
                       f.getDarkGlass(),f.getIconOnly(),amount,accent,w);
                }finally{if(save>0)c.restoreToCount(save);}
            }
            if(drawn)conceal();else if(!optics)restore();
        }
        public boolean drawFixedNavigationSlot(Canvas c,int i,int selected,boolean dark,float x,float sourceY,float span){
            if(!ready() || !MusicGeometry.canTap(i,count,count) || span<=0)return false;
            float unit=Math.max(1,Math.min(source.getHeight(),source.getWidth()/(float)count));
            Boolean active=renderer.getOpticalSelected();
            if(active==null && host.getDrawingNavigationForIndicatorOptics$app())
                active=host.isNavigationSlotInsideIndicator$app(x,sourceY);
            boolean ok=paint(c,i,x,host.getHeight()*.5f,span/unit,active,dark,true,0,null,span);
            if(ok)conceal();
            return ok;
        }
    }
}
