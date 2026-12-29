package tabs.samsung321;
import android.view.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.animation.ValueAnimator;

public final class SamsungBar {
    private View hidden, shell;
    private ViewGroup source;
    private Drawable background;
    private float elevation;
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
    public void restore() {
        if(hidden!=null && hidden.getVisibility()==View.GONE)hidden.setVisibility(View.VISIBLE);
        if(shell!=null) {
            if(shell.getBackground()==null && background!=null)shell.setBackground(background);
            if(shell.getElevation()==0)shell.setElevation(elevation);
        }
        hidden=shell=source=null; background=null; motion=null; down=false; previous=0;
    }
    public void update(View bar, ViewGroup row) {
        if(row==null || !row.isAttachedToWindow() || !bar.isShown() || bar.getAlpha()<=0 ||
           bar.getWidth()==0 || bar.getHeight()==0 || contains(row,bar) ||
           !(row.getParent() instanceof ViewGroup)) { restore(); return; }
        ViewGroup host=(ViewGroup)row.getParent();
        int n=row.getChildCount();
        if(!accepts(bar.getContext().getPackageName(),host.getClass().getName(),n)){
            restore();return;
        }
        // Never collapse a parent of the replacement or a sibling action such as Search.
        View target=host;
        for(int i=0;i<host.getChildCount();i++){
            View child=host.getChildAt(i);
            if(child!=row && child.getVisibility()!=View.GONE)target=row;
        }
        if(contains(host,bar))target=row;
        if(hidden!=target || source!=row || count!=n) {
            restore();
            if(!row.isShown() || row.getHeight()<=0 || row.getWidth()<=0)return;
            hidden=target;source=row;count=n;
            if(target==row){
                shell=host; background=host.getBackground(); elevation=host.getElevation();
                host.setBackground(null);host.setElevation(0);
            }
        }
        if(hidden.getVisibility()!=View.GONE)hidden.setVisibility(View.GONE);
    }
    public boolean active(){return hidden!=null;}
    public boolean isCollapsed(View v){return v!=null && v==hidden && v.getVisibility()==View.GONE;}
    public boolean owns(View v){return hidden!=null && contains(hidden,v) && hidden.isAttachedToWindow();}
    public int clip(View owner, Canvas canvas) {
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
