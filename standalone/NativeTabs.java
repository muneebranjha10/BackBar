package tabs;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.Locale;

/** Resolve native tab sources for the shared GlassHostLayout renderer. */
public final class NativeTabs {
    private static final String GALLERY = "com.samsung.android.gallery.widget.bottom.BottomTabLayout";


    private static final String[] GALLERY_LABELS = {"photos","pictures","albums","collections","stories","menu","more","search"};

    // Same exact host and slot contracts as LiquidBar SamsungTabs.kt.
    private static final String PHONE="com.samsung.android.dialer.tab.view.TabLayout";
    private static final String CLOCK="com.sec.android.app.clockpackage.common.view.ClockTabLayout";

    private static boolean matches(View host,int slots) {
        if(slots!=3 && slots!=4)return false;
        if(named(host,slots==3?PHONE:CLOCK))return true;
        String pkg=slots==3?"com.samsung.android.dialer":"com.sec.android.app.clockpackage";
        String type=host.getClass().getName();
        // Require the host package, tab semantics, count/selection API and bottom geometry.
        return pkg.equals(host.getContext().getPackageName()) &&
            (type.startsWith(pkg+".") || type.startsWith("com.google.android.material.tabs.")) &&
            type.toLowerCase(Locale.ROOT).contains("tab");
    }

    private static final class Access {
        final java.lang.reflect.Method count,selected;
        Access(Class<?> type) throws ReflectiveOperationException {
            count=type.getMethod("getTabCount");
            selected=type.getMethod("getSelectedTabPosition");
        }
    }
    private static Access access;

    public static Integer selectedSamsung(ViewGroup row,int slots) {
        if(row==null || !(row.getParent() instanceof ViewGroup))return null;
        ViewGroup host=(ViewGroup)row.getParent();
        if(!matches(host,slots) || 
           row.getChildCount()!=slots || !host.isShown() || !host.isAttachedToWindow())return null;
        try {
            if(access==null || !access.count.getDeclaringClass().isInstance(host)
                    || !access.selected.getDeclaringClass().isInstance(host))access=new Access(host.getClass());
            if(((Integer)access.count.invoke(host))!=slots)return null;
            int index=(Integer)access.selected.invoke(host);
            if(index<0 || index>=slots)return null;
            View selected=row.getChildAt(index);
            float center=selected.getX()+selected.getWidth()*.5f;
            int rank=0;
            for(int i=0;i<slots;i++){
                View tab=row.getChildAt(i);
                if(tab.getWidth()<=0 || !tab.isShown())return null;
                if(tab.getX()+tab.getWidth()*.5f<center)rank++;
            }
            return rank;
        }catch(ReflectiveOperationException | RuntimeException e){return null;}
    }

    public static ViewGroup findSamsung(View root,int slots) {
        if(root==null || !root.isHardwareAccelerated() || !root.isAttachedToWindow())return null;
        android.view.accessibility.AccessibilityManager am=root.getContext().getSystemService(
                android.view.accessibility.AccessibilityManager.class);
        if(am!=null && am.isTouchExplorationEnabled())return null;
        float dp=root.getResources().getDisplayMetrics().density;
        if(root.getWidth()<slots*46*dp)return null;
        int[] xy=new int[2];
        root.getLocationInWindow(xy);
        return locate(root,slots,xy[1]+root.getHeight(),dp,0,xy);
    }

    private static ViewGroup locate(View v,int slots,int bottom,float dp,int depth,int[] xy) {
        if(!(v instanceof ViewGroup) || depth>32 || v.getVisibility()!=View.VISIBLE ||
                v.getWidth()<slots*24*dp || v.getHeight()<28*dp)return null;
        ViewGroup host=(ViewGroup)v;
        if(matches(host,slots) && host.isEnabled()){
            for(int j=0;j<host.getChildCount();j++){
                if(!(host.getChildAt(j) instanceof ViewGroup))continue;
                ViewGroup row=(ViewGroup)host.getChildAt(j);
                if(row.getChildCount()==slots && selectedSamsung(row,slots)!=null &&
                   count(row)==slots && valid(row,false,true,bottom,dp,xy))return row;
            }
        }
        for(int i=host.getChildCount()-1;i>=0;i--){
            ViewGroup row=locate(host.getChildAt(i),slots,bottom,dp,depth+1,xy);
            if(row!=null)return row;
        }
        return null;
    }

    private NativeTabs() {}

    private static boolean named(View v,String name) {
        return v.getClass().getName().equals(name);
    }

    private static boolean label(CharSequence text,boolean snap) {
        if(text==null || text.length()>80)return false;
        String s=text.toString().trim().toLowerCase(Locale.ROOT);
        for(String word:GALLERY_LABELS){
            if(!s.startsWith(word))continue;
            if(s.length()==word.length() || " ,:".indexOf(s.charAt(word.length()))>=0)return true;
        }
        return false;
    }

    private static boolean known(View v,boolean snap,int depth) {

        if(label(v.getContentDescription(),snap) || (v instanceof TextView && label(((TextView)v).getText(),snap)))return true;
        if(depth>0 && v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(known(g.getChildAt(i),snap,depth-1))return true;
        }
        return false;
    }

    static View action(View v,int depth) {
        if(v.getVisibility()!=View.VISIBLE || !v.isEnabled())return null;
        // Material tab views override performClick without installing a listener.
        if(v.hasOnClickListeners() || v.isClickable())return v;
        if(depth<=0 || !(v instanceof ViewGroup))return null;
        ViewGroup g=(ViewGroup)v;
        View hit=null;
        for(int i=0;i<g.getChildCount();i++){
            View c=action(g.getChildAt(i),depth-1);
            if(c==null)continue;
            if(hit!=null)return null;
            hit=c;
        }
        return hit;
    }

    private static boolean slot(View v) {
        return v.getVisibility()==View.VISIBLE && v.getWidth()>0 &&
               (v.isSelected() || v.isActivated() || action(v,4)!=null);
    }

    public static int stamp(ViewGroup row){
        int h=System.identityHashCode(row);
        for(int i=0;i<row.getChildCount();i++){
            View child=row.getChildAt(i);
            h=31*h+System.identityHashCode(child);
            h=31*h+child.getVisibility();
            h=31*h+child.getWidth();
            h=31*h+child.getHeight();
        }
        return h==0?1:h;
    }

    public static int count(ViewGroup g) {
        int n=0;
        for(int i=0;i<g.getChildCount();i++)if(slot(g.getChildAt(i)))n++;
        return n;
    }

    static boolean menuLabel(View v,int depth) {
        CharSequence label=v instanceof TextView?((TextView)v).getText():v.getContentDescription();
        if(label!=null && label.toString().trim().equalsIgnoreCase("menu"))return true;
        if(depth>0 && v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(menuLabel(g.getChildAt(i),depth-1))return true;
        }
        return false;
    }

    public static boolean tap(ViewGroup g,int index,int total) {
        if(g==null || !g.isAttachedToWindow() || !g.isShown() || !g.isEnabled() || index<0 || index>=total || count(g)!=total)return false;
        // Use screen position even if the framework inserted children in another order.
        for(int i=0;i<g.getChildCount();i++){
            View c=g.getChildAt(i);
            if(!slot(c))continue;
            float center=c.getX()+c.getWidth()*.5f;
            int rank=0;
            for(int j=0;j<g.getChildCount();j++){
                View other=g.getChildAt(j);
                if(j!=i && slot(other) && other.getX()+other.getWidth()*.5f<center)rank++;
            }
            if(rank!=index)continue;
            if(!c.isEnabled() || !c.isShown() || !c.isAttachedToWindow())return false;
            // Do not guess during a relayout where two slots share a center.
            for(int j=0;j<g.getChildCount();j++){
                View other=g.getChildAt(j);
                if(j!=i && slot(other) && Math.abs(center-other.getX()-other.getWidth()*.5f)<1f)
                    return false;
            }
            if(g.getParent() instanceof View && named((View)g.getParent(),GALLERY))
                return GalleryGlass.select(g,c);
            if(g.getParent() instanceof View && matches((View)g.getParent(),total)){
                if(selectedSamsung(g,total)==null || !((View)g.getParent()).isEnabled() ||
                        !c.isAttachedToWindow() || !c.isEnabled() || !c.isShown())return false;
                View target=action(c,4);
                if(target==null || !target.isAttachedToWindow() || !target.isShown())return false;
                boolean handled=target.performClick();
                g.postInvalidateDelayed(500L);
                return handled || c.isSelected() || c.isActivated();
            }
            View target=action(c,4);
            if(target==null)return c.isSelected() || c.isActivated();
            return target.isAttachedToWindow() && target.performClick();
        }
        return false;
    }

    public static ViewGroup find(View root,boolean snap) {
        if(root==null || root.getWidth()<=0 || root.getHeight()<=0)return null;
        int[] xy=new int[2];
        root.getLocationInWindow(xy);
        int bottom=xy[1]+root.getHeight();
        float dp=root.getResources().getDisplayMetrics().density;
        View host;
        if(snap)return null;
        host=root.findViewById(0x7f090920);
        if(host instanceof ViewGroup && named(host,GALLERY))return gallery((ViewGroup)host,bottom,dp,xy);
        return walk(root,snap,false,bottom,dp,0,xy);
    }

    private static ViewGroup gallery(ViewGroup host,int bottom,float dp,int[] xy) {
        // Gallery 15.9.02.2 uses a wrap-content floating host. Its first child is the tab strip.
        if(!host.isShown() || host.getChildCount()==0)return null;
        for(int i=0;i<host.getChildCount();i++){
            View row=host.getChildAt(i);
            if(row instanceof ViewGroup && valid((ViewGroup)row,false,true,bottom,dp,xy)){
                GalleryGlass.hideIndicators((ViewGroup)row);
                return (ViewGroup)row;
            }
        }
        return null;
    }

    private static boolean valid(ViewGroup g,boolean snap,boolean anchored,int bottom,float dp,int[] xy) {
        int n=g.getChildCount();
        if(n<3 || n>12 || g.getHeight()<28*dp || g.getHeight()>128*dp || !g.isShown())return false;
        g.getLocationInWindow(xy);
        float gap=(bottom-xy[1]-g.getHeight())/dp;
        if(gap < -8 || gap>128)return false;
        int hits=0,k=0;
        for(int i=0;i<n;i++){
            View c=g.getChildAt(i);
            if(!slot(c))continue;
            if(c.getWidth()<24*dp || c.getHeight()<20*dp)return false;
            float x=c.getX()+c.getWidth()*.5f;
            for(int j=0;j<i;j++){
                View p=g.getChildAt(j);
                if(slot(p) && Math.abs(x-p.getX()-p.getWidth()*.5f)<24*dp)return false;
            }
            k++;
            if(!anchored && known(c,snap,4))hits++;
        }
        if(k<3 || k>5)return false;
        return anchored || hits>=2;
    }

    private static ViewGroup walk(View v,boolean snap,boolean anchored,int bottom,float dp,int depth,int[] xy) {
        if(!(v instanceof ViewGroup) || depth>26 || v.getVisibility()!=View.VISIBLE ||
           v.getWidth()<84*dp || v.getHeight()<28*dp)return null;
        ViewGroup g=(ViewGroup)v;
        if(!snap && named(g,GALLERY))return gallery(g,bottom,dp,xy);

        if(valid(g,snap,anchored,bottom,dp,xy))return g;
        for(int i=g.getChildCount()-1;i>=0;i--){
            ViewGroup row=walk(g.getChildAt(i),snap,anchored,bottom,dp,depth+1,xy);
            if(row!=null)return row;
        }
        return null;
    }
}
