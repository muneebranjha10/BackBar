package tabs.samsung321;
import android.view.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.animation.ValueAnimator;

public final class SamsungBar {
    private View hidden;
    private ViewGroup source;
    private NavigationTabMotion motion;
    private final Path capsule = new Path();
    private int width, height, count;
    private long previous;
    private boolean down;
    public float x, sx, sy, lift;

    private static boolean contains(View parent, View child) {
        for(View v=child;v!=null;v=v.getParent() instanceof View?(View)v.getParent():null)
            if(v==parent)return true;
        return false;
    }
    static boolean accepts(String pkg,String host,int n) {
        switch(pkg) {
        case "com.samsung.android.dialer":
            return n==3 && host.equals(pkg+".tab.view.TabLayout");
        case "com.sec.android.app.clockpackage":
            return n==4 && host.equals(pkg+".common.view.ClockTabLayout");
        case "com.sec.android.gallery3d":
            return n>=3 && n<=5 && host.equals("com.samsung.android.gallery.widget.bottom.BottomTabLayout");
        default: return false;
        }
    }
    // Keep references only for this overlay's lifetime. Samsung can reinstall
    // the surface drawable when changing page, wallpaper or dark mode.
    private static final class Surface {
        View view;
        Drawable bg,fg;
        float elevation,z;
        void clear(View v){
            if(view!=v){restore();view=v;}
            if(v.getBackground()!=null){bg=v.getBackground();v.setBackground(null);}
            if(v.getForeground()!=null){fg=v.getForeground();v.setForeground(null);}
            if(v.getElevation()!=0){elevation=v.getElevation();v.setElevation(0);}
            if(v.getTranslationZ()!=0){z=v.getTranslationZ();v.setTranslationZ(0);}
        }
        void restore(){
            if(view==null)return;
            if(bg!=null && view.getBackground()==null)view.setBackground(bg);
            if(fg!=null && view.getForeground()==null)view.setForeground(fg);
            if(view.getElevation()==0)view.setElevation(elevation);
            if(view.getTranslationZ()==0)view.setTranslationZ(z);
            view=null;bg=fg=null;elevation=z=0;
        }
    }
    private final Surface[] layers=new Surface[8];
    private final ViewGroup[] chain=new ViewGroup[8];
    private final View[] decorations=new View[8];
    private int ornaments;
    private static ViewGroup parent(View v){
        return v.getParent() instanceof ViewGroup?(ViewGroup)v.getParent():null;
    }
    private static boolean passive(View v){
        return !v.isClickable() && !v.isLongClickable() && !v.isFocusable() &&
            v.getContentDescription()==null;
    }
    private static boolean plate(View v,View bar){
        return v.getWidth()>=bar.getWidth()*.48f && v.getWidth()<=bar.getWidth()*1.6f &&
            v.getHeight()>=bar.getHeight()*.45f && v.getHeight()<=bar.getHeight()*1.8f;
    }
    private static String name(View v){
        try {return v.getId()>0?v.getResources().getResourceEntryName(v.getId()):"";}
        catch(android.content.res.Resources.NotFoundException ignored){return "";}
    }
    // SESL draws the projected plate outside the tab frame. Only accept the
    // app-specific frame AND its matching floating bottom ancestor.
    private static final String BOTTOM="com.google.android.material.oneui.floatingactioncontainer.FloatingBottomLayout";
    // One UI projects the plate into its own FrameLayout outside the tab row.
    // Resolve the tab's start_first projection through the component API.
    // Leave end_first, action mode and the toolbar projections intact.
    private final Plate plateController=new Plate();
    private static final class Plate {
        ViewGroup container;
        View projection,first;
        int original;
        long retry;
        static View get(View owner,String method) throws ReflectiveOperationException {
            java.lang.reflect.Method m=owner.getClass().getMethod(method);
            m.setAccessible(true);
            Object result=m.invoke(owner);
            return result instanceof View?(View)result:null;
        }
        void restore(){
            if(first!=null && first.getVisibility()==View.GONE)first.setVisibility(original);
            container=null;projection=null;first=null;retry=0;
        }
        static String outer(String pkg) {
            switch(pkg){
            case "com.samsung.android.dialer": return "floating_bottom_container";
            case "com.sec.android.app.clockpackage": return "floating_bottom_tab_container";
            case "com.sec.android.gallery3d": return "tab_layout_floating_container";
            default:return "";
            }
        }
        static String frame(String pkg){
            switch(pkg){
            case "com.samsung.android.dialer":return "bottom_container";
            case "com.sec.android.app.clockpackage":return "floating_bottom_tab_frame_layout";
            default:return "tab_layout";
            }
        }
        void update(View bar,ViewGroup row){
            if(!bar.isShown()||bar.getAlpha()<=0||bar.getWidth()==0||bar.getHeight()==0){restore();return;}
            if(first!=null && container.isAttachedToWindow() && contains(container,first)
                && container.getRootView()==bar.getRootView() && (row==null || contains(container,row))){
                enforce();return;
            }
            long now=android.os.SystemClock.uptimeMillis();
            if(now<retry)return;
            restore();retry=now+350;
            String pkg=bar.getContext().getPackageName(), id=outer(pkg);
            if(id.isEmpty())return;
            ViewGroup group=null;
            boolean found=false;
            String childId=frame(pkg);
            View cursor=row;
            for(int i=0;i<12 && cursor!=null;i++,cursor=parent(cursor)){
                if(childId.equals(name(cursor)))found=true;
                if(found && BOTTOM.equals(cursor.getClass().getName()) && id.equals(name(cursor))){
                    group=(ViewGroup)cursor;break;
                }
            }
            if(group==null){
                int outerId=bar.getResources().getIdentifier(id,"id",pkg);
                int innerId=bar.getResources().getIdentifier(childId,"id",pkg);
                if(outerId==0||innerId==0)return;
                View candidate=bar.getRootView().findViewById(outerId);
                if(candidate==null || !BOTTOM.equals(candidate.getClass().getName())
                    || candidate.findViewById(innerId)==null)return;
                group=(ViewGroup)candidate;
            }
            try{
                View panel=get(group,"getProjectionView$material_release");
                if(panel==null || !contains(group,panel))return;
                View start=get(panel,"getPrjBgStartFirstView");
                if(start==null || start instanceof ViewGroup || !contains(panel,start)
                        || start==bar || start.isClickable())return;
                original=start.getVisibility();
                container=group;projection=panel;first=start;
                enforce();
                android.util.Log.i("LiquidTabs323",pkg+" plate="+start.getClass().getName()+" host="+id);
            }catch(ReflectiveOperationException|RuntimeException ignored){
                retry=now+3000;
            }
        }
        void enforce(){
            if(first!=null && first.getVisibility()!=View.GONE)first.setVisibility(View.GONE);
        }
    }
    public void sync(View bar,ViewGroup row){
        update(bar,row);
        plateController.update(bar,row);
    }
    public void detach(){
        plateController.restore();
        restore();
    }
    private static boolean projection(View v){
        return v.getClass().getName().endsWith(".SeslProjectionView") && passive(v)
                && (!(v instanceof ViewGroup)||((ViewGroup)v).getChildCount()==0);
    }
    private int oneUi(String pkg,ViewGroup row,int n){
        boolean clock=pkg.equals("com.sec.android.app.clockpackage") && n==4;
        boolean phone=pkg.equals("com.samsung.android.dialer") && n==3;
        if(!clock&&!phone && !(pkg.equals("com.sec.android.gallery3d") && n>=3 && n<=5))return -1;
        String frame=Plate.frame(pkg);
        String outer=Plate.outer(pkg);
        boolean found=frame.equals(name(row));
        int i=0;
        for(ViewGroup p=parent(row);p!=null && i<chain.length;p=parent(p),i++){
            chain[i]=p;
            if(BOTTOM.equals(p.getClass().getName()))return found && outer.equals(name(p))?i:-1;
            if(frame.equals(name(p)))found=true;
        }
        return -1;
    }
    private static boolean decoration(View v,View bar){
        if(!passive(v)||!plate(v,bar))return false;
        if(v.getClass()==View.class)return true;
        String id="";
        try {if(v.getId()>0)id=v.getResources().getResourceEntryName(v.getId()).toLowerCase(java.util.Locale.ROOT);}
        catch(android.content.res.Resources.NotFoundException ignored){}
        return (!(v instanceof ViewGroup)||((ViewGroup)v).getChildCount()==0) &&
            (id.contains("background")||id.endsWith("_bg")||id.contains("shadow")||id.contains("backdrop"));
    }
    private boolean retained(View v){
        for(int i=0;i<ornaments;i++)if(decorations[i]==v)return true;
        return false;
    }
    private void resetLayers(){
        for(Surface s:layers)if(s!=null)s.restore();
        while(ornaments>0){
            View d=decorations[--ornaments];decorations[ornaments]=null;
            if(d.getVisibility()==View.GONE)d.setVisibility(View.VISIBLE);
        }
    }
    public void restore() {
        resetLayers();
        if(hidden!=null && hidden.getVisibility()==View.GONE)hidden.setVisibility(View.VISIBLE);
        hidden=source=null;motion=null;down=false;previous=0;
        java.util.Arrays.fill(chain,null);
    }
    public void update(View bar, ViewGroup row) {
        if(row==null || !row.isAttachedToWindow() || !bar.isShown() || bar.getAlpha()<=0 ||
           bar.getWidth()==0 || bar.getHeight()==0 || contains(row,bar)) { restore();return; }
        if(row!=source && source!=null)restore();
        int n=row.getChildCount();
        String pkg=bar.getContext().getPackageName();
        int exact=oneUi(pkg,row,n);
        int host=exact,depth=exact+1;
        if(exact<0){
        for(ViewGroup p=parent(row);p!=null && depth<4;p=parent(p)){
            chain[depth++]=p;
            if(accepts(pkg,p.getClass().getName(),n)){host=depth-1;break;}
        }
        if(host<0){restore();return;}
        // Only follow compact wrappers directly enclosing the verified tab host.
        for(ViewGroup p=parent(chain[host]);p!=null && depth<host+4;p=parent(p)){
            if(!passive(p)||!plate(p,bar))break;
            chain[depth++]=p;
        }
        }
        View target=row,branch=row;
        int collapse=-1,limit=depth;
        for(int i=0;i<depth;i++){
            ViewGroup group=chain[i];
            boolean replacement=contains(group,bar),other=false;
            for(int j=0;j<group.getChildCount();j++){
                View v=group.getChildAt(j);
                if(v==branch || v.getVisibility()==View.GONE || contains(v,bar))continue;
                if(!(exact>=0 && projection(v)) && !decoration(v,bar)){other=true;break;}
            }
            if(other){
                if(exact<0){limit=i+1;break;}
                branch=group;
                continue;
            }
            if(!replacement && collapse==i-1){target=group;collapse=i;}
            branch=group;
        }
        if(hidden!=target || source!=row || count!=n) {
            if(hidden!=null) {
                resetLayers();
                if(hidden.getVisibility()==View.GONE)hidden.setVisibility(View.VISIBLE);
            }
            if(row.getHeight()<=0 || row.getWidth()<=0 || !row.isShown()){restore();return;}
            hidden=target;source=row;count=n;
        }
        if(hidden.getVisibility()!=View.GONE)hidden.setVisibility(View.GONE);
        for(int i=0;i<layers.length;i++){
            if(i<=collapse || i>=limit){
                if(layers[i]!=null)layers[i].restore();
                continue;
            }
            ViewGroup group=chain[i];
            if(layers[i]==null)layers[i]=new Surface();
            layers[i].clear(group);
            for(int j=0;j<group.getChildCount();j++){
                View v=group.getChildAt(j);
                if(v==bar||v==row||v==hidden||v==source||contains(v,bar)||contains(v,row))continue;
                if(retained(v)){
                    if(v.getVisibility()!=View.GONE)v.setVisibility(View.GONE);
                }else if(v.getVisibility()==View.VISIBLE && ornaments<decorations.length && ((exact>=0 && projection(v)) || decoration(v,bar))){
                    decorations[ornaments++]=v;v.setVisibility(View.GONE);
                }
            }
        }
    }
    public boolean active(){return hidden!=null;}
    public boolean isCollapsed(View v){return v!=null && v==hidden && v.getVisibility()==View.GONE;}
    public boolean owns(View v){return hidden!=null && contains(hidden,v) && hidden.isAttachedToWindow();}
    public int clip(View owner, Canvas canvas) {
        plateController.enforce();
        int w=owner.getWidth(),h=owner.getHeight();
        if(h<=0 || w<h*2)return -1;
        if(w!=width || h!=height){
            width=w;height=h;motion=null;previous=0;down=false;
            capsule.rewind();capsule.addRoundRect(0,0,w,h,h*.5f,h*.5f,Path.Direction.CW);
        }
        int saved=canvas.save();canvas.clipPath(capsule);return saved;
    }
    public boolean frame(View owner,float target,boolean tracking,int slots) {
        if(hidden==null || width<=0 || height<=0 || slots<1 || !Float.isFinite(target))return false;
        if(!ValueAnimator.areAnimatorsEnabled()){motion=null;down=false;return false;}
        float step=(float)width/slots;
        long now=owner.getDrawingTime();
        if(motion==null){
            motion=new NavigationTabMotion(owner.getResources().getDisplayMetrics().density,target*step,step,height);
            previous=now;down=false;
        }
        if(tracking!=down){if(tracking)motion.press();else motion.release();down=tracking;}
        motion.moveTo(target*step,step,tracking);
        motion.advance(now-previous>100 ? 0f : (now-previous)*.001f);
        previous=now;
        x=motion.getCenterPx()/step;
        float panel=motion.panelScale(width,height);
        sx=motion.getScaleX()*panel; sy=motion.getScaleY()*panel;
        lift=motion.getPressProgress();
        if(motion.getNeedsFrame())owner.postInvalidateOnAnimation();
        return true;
    }
}
