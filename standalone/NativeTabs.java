package tabs;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.Locale;

/** Resolve native tab sources for the shared GlassHostLayout renderer. */
public final class NativeTabs {
    private static final String GALLERY = "com.samsung.android.gallery.widget.bottom.BottomTabLayout";
    private static final String HOVA = "com.snap.hova.api.HovaNavView";
    private static final String ICON = "com.snap.hova.api.HovaNavIconContainerView";
    private static final String[] GALLERY_LABELS = {"photos","pictures","albums","collections","stories","menu","more","search"};
    private static final String[] SNAP_LABELS = {"snap map","map","chat","chats","camera","stories","friends","spotlight","discover"};
    private NativeTabs() {}

    private static boolean named(View v,String name) {
        return v.getClass().getName().equals(name);
    }

    private static boolean label(CharSequence text,boolean snap) {
        if(text==null || text.length()>80)return false;
        String s=text.toString().trim().toLowerCase(Locale.ROOT);
        for(String word:snap?SNAP_LABELS:GALLERY_LABELS){
            if(!s.startsWith(word))continue;
            if(s.length()==word.length() || " ,:".indexOf(s.charAt(word.length()))>=0)return true;
        }
        return false;
    }

    private static boolean known(View v,boolean snap,int depth) {
        if(snap && named(v,ICON))return true;
        if(label(v.getContentDescription(),snap) || (v instanceof TextView && label(((TextView)v).getText(),snap)))return true;
        if(depth>0 && v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(known(g.getChildAt(i),snap,depth-1))return true;
        }
        return false;
    }

    private static View action(View v,int depth) {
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
        if(g==null || !g.isShown() || index<0 || index>=total || count(g)!=total)return false;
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
            if(g.getParent() instanceof View && named((View)g.getParent(),GALLERY))
                return GalleryGlass.select(g,c);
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
        if(snap){
            // Snapchat 14.37.0.56 strips resource names. Check the class before using IDs.
            host=root.findViewById(0x7f0b0cfb);
            if(host!=null && named(host,HOVA)){
                View frame=host.findViewById(0x7f0b07ca);
                return walk(frame==null?host:frame,true,true,bottom,dp,0,xy);
            }
        }else{
            host=root.findViewById(0x7f090920);
            if(host instanceof ViewGroup && named(host,GALLERY))return gallery((ViewGroup)host,bottom,dp,xy);
        }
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
            if(known(c,snap,4))hits++;
        }
        if(k<(snap?4:3) || k>5)return false;
        return anchored || hits>=2;
    }

    private static ViewGroup walk(View v,boolean snap,boolean anchored,int bottom,float dp,int depth,int[] xy) {
        if(!(v instanceof ViewGroup) || depth>26 || v.getVisibility()!=View.VISIBLE ||
           v.getWidth()<84*dp || v.getHeight()<28*dp)return null;
        ViewGroup g=(ViewGroup)v;
        if(!snap && named(g,GALLERY))return gallery(g,bottom,dp,xy);
        if(snap && named(g,HOVA))anchored=true;
        if(valid(g,snap,anchored,bottom,dp,xy))return g;
        for(int i=g.getChildCount()-1;i>=0;i--){
            ViewGroup row=walk(g.getChildAt(i),snap,anchored,bottom,dp,depth+1,xy);
            if(row!=null)return row;
        }
        return null;
    }
}
