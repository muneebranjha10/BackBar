import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;
import io.github.offlineglass.hook.*;
import io.github.offlineglass.hook.adapters.*;
import io.github.offlineglass.hook.adapters.youtube.YouTubeAdapter;
import java.util.*;

@SuppressWarnings({"rawtypes","unchecked","deprecation"})
public final class DuoGoogle implements TargetAdapter {
    static final String GOOGLE="com.google.android.googlequicksearchbox", PLAY="com.android.vending";
    final boolean play;
    DuoGoogle(boolean store){play=store;}
    public static List adapters(List input){
        List a=new ArrayList(MusicTabs.adapters(input));
        a.add(new DuoGoogle(false));a.add(new DuoGoogle(true));return a;
    }
    public static Map versions(Map input){
        Map a=new LinkedHashMap(MusicTabs.versions(input));
        a.put(GOOGLE,"17.84.16.ve.arm64");a.put(PLAY,"55.1.15-34 [0] [PR] 1047245551");return a;
    }
    public static List specs(List input){
        List a=new ArrayList(MusicTabs.specs(input));
        for(int i=0;i<2;i++) {
            DuoGoogle d=new DuoGoogle(i==1);
            List labels=d.play?Arrays.asList("Games","Apps","Search","Books","You"):Arrays.asList("Home","Search","Notifications","Activity");
            Set activities=new LinkedHashSet(d.play?Arrays.asList("com.google.android.finsky.activities.MainActivity","com.google.android.finsky.activities.MainActivityPrivate"):
                Arrays.asList("com.google.android.apps.search.googleapp.activity.GoogleAppActivity","com.google.android.apps.search.googleapp.activity.GoogleAppSrpActivity","com.google.android.apps.gsa.searchnow.SearchNowActivity",GOOGLE+".SearchActivity"));
            a.add(new n83(d.getKey(),d.play?PLAY:GOOGLE,d.play?"Google Play Store":"Google",s1.d,activities,
                Collections.singleton(d.play?"google_play_tabs":"googleapp_navigation_bar_container"),Collections.singleton("ComposeView"),
                new LinkedHashSet(labels),null,null,false,false,0,labels,null,Collections.emptyList(),d.getAccentColor(),null,null,null,0x3fe17f00));
        }
        return a;
    }
    public String getKey(){return play?"play_store":"google_search";}
    public Integer getAccentColor(){return 0xff4285f4;}
    public boolean acceptsNavigationSource(ViewGroup v){return v instanceof Bridge && ((Bridge)v).play==play;}
    public Integer estimateSlotCount(ViewGroup v,n83 spec){return acceptsNavigationSource(v)?((Bridge)v).items.size():null;}
    public boolean getObserveWindowTouches(){return false;}
    public boolean getCommitSelectionAfterTap() { return true; }
    public boolean getLiquidMotionEnabled() { return true; }
    public boolean getLogNavigationHierarchy() { return false; }
    public boolean getOwnsNavigationFinding() { return true; }
    public boolean getOwnsNavigationTap() { return true; }
    public boolean getPreserveNativeSourceMetrics() { return true; }
    public boolean getRecheckNavigationBindingOnLayout() { return true; }
    public boolean getRefreshHostGeometryOnRebind() { return true; }
    public boolean getRefreshOpticsOnBarShow() { return true; }
    public boolean getTrackSourceDrawableIdentity() { return true; }

    // The existing GlassHostLayout owns the outer pill and the moving lens.
    // Reuse YouTube's artwork settings without activating its video surface pipeline.
    public boolean getOwnsNavigationDrawing() { return true; }
    public boolean getHideRedrawnNavigationSource() { return false; }
    public boolean getPreserveNativeParentBackground() { return true; }
    public boolean getDrawsNavigationInOptics() { return YouTubeAdapter.INSTANCE.getDrawsNavigationInOptics(); }
    public boolean getUsesNavigationOpticalMix() { return YouTubeAdapter.INSTANCE.getUsesNavigationOpticalMix(); }
    public boolean getSuppressPlatformElevation() { return YouTubeAdapter.INSTANCE.getSuppressPlatformElevation(); }
    public boolean getGlasmioLabelInlineActions() { return YouTubeAdapter.INSTANCE.getGlasmioLabelInlineActions(); }
    public boolean getSkipNavigationSnapshot() { return YouTubeAdapter.INSTANCE.getSkipNavigationSnapshot(); }
    public boolean getKeepsBackdropDuringTapTransition() { return YouTubeAdapter.INSTANCE.getKeepsBackdropDuringTapTransition(); }
    public boolean getUsesContentDarkMode() { return YouTubeAdapter.INSTANCE.getUsesContentDarkMode(); }
    public AppNavigationState createNavigationState(Context c){return new State(null);}
    public AppNavigationState createNavigationState(Context c,GlassHostLayout h){return new State(h);}

    // Never give the module a whole Compose screen as a navigation source.
    public NavigationCandidate findNavigation(View root,n83 spec){
        if(root==null || Build.VERSION.SDK_INT<34 || Looper.myLooper()!=Looper.getMainLooper() ||
           !(play?PLAY:GOOGLE).equals(root.getContext().getPackageName()))return null;
        View content=root.getRootView().findViewById(android.R.id.content);
        if(!(content instanceof FrameLayout) || !content.isAttachedToWindow())return null;
        FrameLayout frame=(FrameLayout)content;
        Bridge b=null;
        for(int i=0;i<frame.getChildCount();i++)if(frame.getChildAt(i) instanceof Bridge)b=(Bridge)frame.getChildAt(i);
        if(b==null){
            if(frame.isInLayout() || frame.getWidth()==0)return null;
            b=new Bridge(frame,play);
            frame.addView(b,new FrameLayout.LayoutParams(-1,1,Gravity.BOTTOM));
        }
        if(!b.refresh(false) || b.getHeight()<2 || b.getWidth()==0)return null;
        return new NavigationCandidate(b,b.items.size(),100);
    }

    static final class Item {
        final Rect bounds=new Rect();
        String label="";
        boolean selected;
        View view;
        AccessibilityNodeInfo node;
        boolean click(){
            if(view!=null)return view.isAttachedToWindow() && view.isShown() && view.isEnabled() && view.performClick();
            return node!=null && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
    }

    static final class Bridge extends FrameLayout implements ViewTreeObserver.OnPreDrawListener {
        final FrameLayout frame;
        final boolean play;
        final float dp;
        final int[] loc=new int[2];
        final ArrayList<Item> items=new ArrayList<>();
        final ArrayList<Item> found=new ArrayList<>();
        int selected, budget;
        long next;
        boolean active;
        Bridge(FrameLayout f,boolean p){
            super(f.getContext());frame=f;play=p;dp=getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setFocusable(false);setClickable(false);
        }
        protected void onAttachedToWindow(){
            super.onAttachedToWindow();getViewTreeObserver().addOnPreDrawListener(this);
        }
        protected void onDetachedFromWindow(){
            if(getViewTreeObserver().isAlive())getViewTreeObserver().removeOnPreDrawListener(this);
            clear();super.onDetachedFromWindow();
        }
        public boolean onPreDraw(){refresh(false);return true;}
        void clear(){
            items.clear();found.clear();active=false;
            if(getBackground()!=null)setBackground(null);
            if(getVisibility()!=INVISIBLE)setVisibility(INVISIBLE);
        }
        void paintBase(boolean dark){
            if(!active && !items.isEmpty()){
                active=true;
                setBackgroundColor(dark?0xff131416:0xfff8f9fc);
            }
        }
        static String text(CharSequence c){return c==null?"":c.toString().trim();}
        static String label(View v,int depth){
            if(depth>4)return "";
            String s=text(v.getContentDescription());
            if(s.isEmpty() && v instanceof TextView)s=text(((TextView)v).getText());
            if(s.isEmpty() && v instanceof ViewGroup){
                ViewGroup g=(ViewGroup)v;
                for(int i=0;i<g.getChildCount() && s.isEmpty();i++)s=label(g.getChildAt(i),depth+1);
            }
            return s;
        }
        boolean near(Rect r){
            return r.bottom>=loc[1]+frame.getHeight()-76*dp && r.height()>=32*dp && r.height()<=104*dp;
        }
        void virtual(AccessibilityNodeInfo n,int depth){
            if(n==null || depth>24 || --budget<0)return;
            Rect r=new Rect();n.getBoundsInScreen(r);
            if(depth>0 && !r.isEmpty() && r.bottom<loc[1]+frame.getHeight()-80*dp)return;
            if(n.isEnabled() && n.isClickable() && near(r)){
                Item t=new Item();t.node=n;t.bounds.set(r);
                t.selected=n.isSelected() || n.isChecked();
                t.label=text(n.getText());if(t.label.isEmpty())t.label=text(n.getContentDescription());
                for(int k=0;k<Math.min(4,n.getChildCount()) && t.label.isEmpty();k++){
                    AccessibilityNodeInfo c=n.getChild(k);
                    if(c!=null){t.label=text(c.getText());if(t.label.isEmpty())t.label=text(c.getContentDescription());}
                }
                if(!t.label.isEmpty()){found.add(t);return;}
            }
            for(int k=0;k<n.getChildCount() && budget>0;k++)virtual(n.getChild(k),depth+1);
        }
        void scan(View v,int depth,boolean nativeRow){
            if(depth>32 || --budget<0 || v==this || v instanceof GlassHostLayout || !v.isShown() || v.getAlpha()<.05f)return;
            int[] pos=new int[2];v.getLocationOnScreen(pos);
            Rect r=new Rect(pos[0],pos[1],pos[0]+v.getWidth(),pos[1]+v.getHeight());
            if(r.bottom<loc[1]+frame.getHeight()-80*dp)return;
            if(nativeRow && v.isClickable() && v.isEnabled() && near(r)){
                String s=label(v,0);
                if(!s.isEmpty()){
                    Item t=new Item();t.view=v;t.bounds.set(r);t.label=s;
                    t.selected=v.isSelected()||v.isActivated()||(v instanceof Checkable && ((Checkable)v).isChecked());
                    found.add(t);return;
                }
            }
            if(v instanceof ViewGroup){
                ViewGroup g=(ViewGroup)v;
                AccessibilityNodeProvider provider=g.getAccessibilityNodeProvider();
                if(provider!=null && g.getWidth()>=frame.getWidth()*.85f){
                    AccessibilityNodeInfo n=provider.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID);
                    if(n!=null){
                        n.setQueryFromAppProcessEnabled(g,true);
                        virtual(n,0);
                        if(n.getChildCount()>0)return;
                    }
                }
                for(int i=g.getChildCount()-1;i>=0 && budget>0;i--)scan(g.getChildAt(i),depth+1,nativeRow);
            }
        }
        boolean refresh(boolean force){
            long now=SystemClock.uptimeMillis();
            if(!force && now<next)return !items.isEmpty();
            next=now+250;
            try{
                WindowInsets in=frame.getRootWindowInsets();
                if(in==null || in.isVisible(WindowInsets.Type.ime()) || !frame.isShown()){clear();return false;}
                frame.getLocationOnScreen(loc);
                found.clear();budget=280;
                int id=play?0:getResources().getIdentifier("googleapp_navigation_bar_container","id",GOOGLE);
                View container=id==0?null:frame.findViewById(id);
                scan(container!=null?container:frame,0,container!=null);
                Item chosen=null;int selections=0;
                for(Item i:found)if(i.selected){chosen=i;selections++;}
                if(chosen==null){clear();return false;}
                ArrayList<Item> row=new ArrayList<>();
                for(Item i:found)if(Math.abs(i.bounds.centerY()-chosen.bounds.centerY())<12*dp){
                    int k=0;while(k<row.size() && row.get(k).bounds.left<i.bounds.left)k++;
                    row.add(k,i);
                }
                int[][] boxes=new int[row.size()][4];selections=0;
                for(int k=0;k<row.size();k++){
                    Item t=row.get(k);Rect r=t.bounds;
                    boxes[k]=new int[]{r.left-loc[0],r.top-loc[1],r.right-loc[0],r.bottom-loc[1]};
                    if(t.selected)selections++;
                }
                if(!Row.valid(frame.getWidth(),frame.getHeight(),dp,boxes,selections)){clear();return false;}
                selected=row.indexOf(chosen);items.clear();items.addAll(row);
                FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)getLayoutParams();
                int gap=Math.max(0,frame.getHeight()-boxes[0][3]);
                int height=boxes[0][3]-boxes[0][1];
                if(lp.height!=height || lp.bottomMargin!=gap){
                    lp.height=height;lp.bottomMargin=gap;setLayoutParams(lp);
                }
                if(getVisibility()!=VISIBLE)setVisibility(VISIBLE);
                return true;
            }catch(RuntimeException unavailable){clear();next=now+1200;return false;}
        }
    }
    public static final class State implements AppNavigationState {
        final GlassHostLayout host;
        final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        Bridge b;
        State(GlassHostLayout h){host=h;}
        void bind(ViewGroup v){
            if(v==b)return;
            if(b!=null){b.active=false;b.setBackground(null);}
            b=v instanceof Bridge?(Bridge)v:null;
        }
        public void prepare(ViewGroup v,nk0 cb){bind(v);}
        public boolean getReadyForDrawing(){
            if(host!=null)bind(host.getNavigationSource$app());
            return b!=null && b.isAttachedToWindow() && b.isShown() && !b.items.isEmpty();
        }
        public boolean drawsNavigationContent(){return getReadyForDrawing();}
        public boolean beforeHostDraw(View v,ViewGroup nav){bind(nav);return getReadyForDrawing();}
        public void suppressNativeChrome(ViewGroup nav){bind(nav);}
        public Boolean suppressRedrawnSource(){return Boolean.FALSE;}
        public Integer resolveSelectedIndex(ViewGroup v,int n){
            bind(v);return b!=null && b.items.size()==n && n>0?b.selected:null;
        }
        public boolean performTap(View h,ViewGroup v,int i,int n){
            bind(v);
            if(b==null || i<0 || i>=n || b.items.size()!=n)return false;
            String label=b.items.get(i).label;
            if(!b.refresh(true)||b.items.size()!=n||!label.equals(b.items.get(i).label))return false;
            try{
                boolean ok=b.items.get(i).click();b.next=0;b.postInvalidateOnAnimation();return ok;
            }catch(RuntimeException stale){b.clear();return false;}
        }
        public List getGlasmioTabLabels(){
            ArrayList<String> labels=new ArrayList<>();
            if(b!=null)for(Item t:b.items)labels.add(t.label);
            return labels;
        }
        public void onHostDetached(){bind(null);}
        public void dispose(){bind(null);}
        void slot(Canvas c,int index,float x,float y,float px,float width,boolean selected,boolean dark,float label,float text,int accent){
            String name=b.items.get(index).label;
            String key=name.toLowerCase(Locale.ROOT);
            int save=c.save();
            c.translate(x,y-label*text*.59f);c.scale(px/24f,px/24f);
            ink.setColor(selected?accent:(dark?0xfff0f2f6:0xff333941));
            ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(1.9f);
            ink.setStrokeJoin(Paint.Join.ROUND);ink.setStrokeCap(Paint.Cap.ROUND);
            path.reset();
            if(key.contains("search")){
                c.drawCircle(-2,-2,6.7f,ink);c.drawLine(3,3,9,9,ink);
            }else if(key.contains("game")){
                c.drawRoundRect(-10,-6,10,7,5,5,ink);
                c.drawLine(-7,0,-2,0,ink);c.drawLine(-4.5f,-2.5f,-4.5f,2.5f,ink);
                c.drawPoint(4,2,ink);c.drawPoint(7,-1,ink);
            }else if(key.contains("home")||key.contains("discover")){
                path.moveTo(-9,-1);path.lineTo(0,-9);path.lineTo(9,-1);path.lineTo(9,9);
                path.lineTo(3,9);path.lineTo(3,2);path.lineTo(-3,2);path.lineTo(-3,9);path.lineTo(-9,9);path.close();c.drawPath(path,ink);
            }else if(key.contains("notification")){
                path.moveTo(-8,6);path.quadTo(-6,3,-6,-3);path.cubicTo(-6,-11,6,-11,6,-3);
                path.quadTo(6,3,8,6);path.close();c.drawPath(path,ink);c.drawLine(-1,9,1,9,ink);
            }else if(key.contains("book")||key.contains("saved")||key.contains("collection")){
                path.moveTo(-7,-9);path.lineTo(7,-9);path.lineTo(7,9);path.lineTo(0,4);path.lineTo(-7,9);path.close();c.drawPath(path,ink);
            }else if(key.contains("apps")){
                for(int i=-1;i<=1;i+=2)for(int j=-1;j<=1;j+=2)c.drawRoundRect(i*5-3,j*5-3,i*5+3,j*5+3,1,1,ink);
            }else if(key.contains("activity")){
                c.drawCircle(0,0,9,ink);c.drawLine(0,-5,0,0,ink);c.drawLine(0,0,4,3,ink);
            }else if(key.equals("you")||key.contains("profile")){
                c.drawCircle(0,-5,4,ink);c.drawArc(-8,2,8,15,180,180,false,ink);
            }else{
                ink.setStyle(Paint.Style.FILL);ink.setTextAlign(Paint.Align.CENTER);ink.setTextSize(18);
                c.drawText(name,0,name.offsetByCodePoints(0,1),0,6,ink);
            }
            c.restoreToCount(save);
            if(label>0 && text>0){
                ink.setStyle(Paint.Style.FILL);ink.setTextAlign(Paint.Align.CENTER);ink.setTextSize(text);
                ink.setAlpha(Math.min(255,Math.round(255*label)));
                String s=android.text.TextUtils.ellipsize(name,new android.text.TextPaint(ink),width*.94f,android.text.TextUtils.TruncateAt.END).toString();
                c.drawText(s,x,y+px*.5f+text*.47f,ink);
            }
        }
        public void draw(Canvas c, AdapterNavigationFrame f) {
            if (!getReadyForDrawing()) return;
            b.paintBase(f.getDarkGlass());
            final float dp = f.getDensity();
            final float slot = f.getArtworkSlotWidth();
            final float cy = f.getHeight() * .5f;
            final float basePx = f.getGlasmio() ? f.getGlasmioIconPx() : 26f * dp;
            final float scale = (f.getGlasmio() ? 1f : f.getIconScale()) * f.getExtraScale();
            final List<Integer> indices = f.getEnabledIndices();
            final boolean optics = host != null && host.getDrawingNavigationForIndicatorOptics$app();
            for (int position = 0; position < indices.size(); position++) {
                int index = indices.get(position);
                if (index < 0 || index >= b.items.size()) continue;
                float cx = Row.center(position, slot, dp);
                boolean selected = index == f.getSelectedIndex();
                if (optics && !f.getFeedCollapseActive())
                    selected = f.getGlasmio() || host.isNavigationSlotInsideIndicator$app(cx, cy);
                float label = f.getIconOnly() ? 0 : f.labelFraction(index);
                float px = Row.size(basePx, scale, slot, f.getHeight(), label);
                int save = f.getFeedCollapseActive() ? f.beginFeedArtwork(c, position, index, cx) : 0;
                if (save < 0) continue;
                try {
                    slot(c, index, cx, cy, px, slot, selected, f.getDarkGlass(), label,
                            f.getTextSize() * f.getScaledDensity(), f.getAccentColor());
                } finally {
                    if (save > 0) c.restoreToCount(save);
                }
            }
        }

        public boolean drawFixedNavigationSlot(Canvas c, int index, int selected, boolean dark,
                                               float cx, float sourceY, float span) {
            if (!getReadyForDrawing() || index < 0 || index >= b.items.size()) return false;
            float h = host == null ? sourceY * 2f : host.getHeight();
            if (h <= 0 || span <= 0) return false;
            boolean active = index == selected;
            if (host != null && host.getDrawingNavigationForIndicatorOptics$app())
                active = host.isNavigationSlotInsideIndicator$app(cx, h * .5f);
            slot(c, index, cx, h * .5f, Math.min(span * .50f, h * .52f), span,
                    active, dark, 0, 0, 0xff4285f4);
            return true;
        }
    }
}
