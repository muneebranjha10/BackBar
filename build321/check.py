"""Run production row-management code against small Android view test doubles."""
from pathlib import Path
import subprocess
def emit(name,body):
    p=Path('mock')/(name.replace('.','/')+'.java')
    p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text('package '+name.rsplit('.',1)[0]+'; public '+body)
emit('android.graphics.drawable.Drawable','class Drawable {}')
emit('android.content.res.Resources','class Resources { public static class NotFoundException extends RuntimeException {} public int getIdentifier(String id,String t,String pkg){return 0;} public String getResourceEntryName(int id){return new String[]{"","bottom_container","floating_bottom_container","floating_bottom_tab_frame_layout","floating_bottom_tab_container","floating_bottom_frame_layout","tab_layout","tab_layout_floating_container"}[id];} }')
emit('android.os.SystemClock','class SystemClock {public static long uptimeMillis(){return 10000;}}')
emit('android.util.Log','class Log {public static int i(String tag,String s){return 0;}}')
emit('android.graphics.Path','class Path {}')
emit('android.animation.ValueAnimator','class ValueAnimator {}')
emit('android.view.View','''class View {
 public static final int VISIBLE=0,GONE=8;
 public String pkg;public ViewGroup parent;int visibility;
 public View getRootView(){return parent==null?this:parent.getRootView();}
 public View findViewById(int id){return null;}
 public View getContext(){return this;}public String getPackageName(){return pkg;}
 public int getVisibility(){return visibility;}public void setVisibility(int a){visibility=a;}
 public View getParent(){return parent;}public boolean isAttachedToWindow(){return true;}
 public float getAlpha(){return 1;} public int getHeight(){return 120;}public int getWidth(){return 900;}
 public boolean isShown(){return visibility==0 && (parent==null||parent.isShown());}
 public boolean button;public boolean isClickable(){return button;}public boolean isLongClickable(){return false;}
 public boolean isFocusable(){return false;}public String getContentDescription(){return null;}
 public int id;public int getId(){return id;} public android.content.res.Resources getResources(){return new android.content.res.Resources();}
 private float elevation,z;private android.graphics.drawable.Drawable bg,fg;
 public float getElevation(){return elevation;} public void setElevation(float f){elevation=f;}
 public float getTranslationZ(){return z;} public void setTranslationZ(float f){z=f;}
 public android.graphics.drawable.Drawable getForeground(){return fg;}public void setForeground(android.graphics.drawable.Drawable d){fg=d;}
 public android.graphics.drawable.Drawable getBackground(){return bg;}
 public void setBackground(android.graphics.drawable.Drawable d){bg=d;}
}''')
emit('android.view.ViewGroup','''class ViewGroup extends View {
 public java.util.ArrayList<View> children=new java.util.ArrayList<>();
 public void add(View v){children.add(v);v.parent=this;}
 public int getChildCount(){return children.size();}
 public View getChildAt(int i){return children.get(i);}
}''')
emit('com.google.android.material.oneui.floatingactioncontainer.FloatingBottomLayout','''class FloatingBottomLayout extends android.view.ViewGroup {
 public int getHeight(){return 400;}
 public static class ObfuscatedPanel extends android.view.ViewGroup {
    public android.view.View start=new android.view.View(),end=new android.view.View();
    public ObfuscatedPanel(){add(start);add(end);}
    public android.view.View getPrjBgStartFirstView(){return start;}
 }
 public ObfuscatedPanel panel=new ObfuscatedPanel();
 public ObfuscatedPanel getProjectionView$material_release(){return panel;}
}''')
emit('com.google.android.material.oneui.floatingactioncontainer.SeslProjectionView','class SeslProjectionView extends android.view.View { public int getWidth(){return 1800;} }')
cases=[('com.samsung.android.dialer','com.samsung.android.dialer.tab.view.TabLayout',3),
('com.sec.android.app.clockpackage','com.sec.android.app.clockpackage.common.view.ClockTabLayout',4),
('com.sec.android.gallery3d','com.samsung.android.gallery.widget.bottom.BottomTabLayout',5)]
test='''class Check {
 static void check(String pkg,android.view.ViewGroup host,int n) {
    android.view.ViewGroup row=new android.view.ViewGroup();
    android.view.View bar=new android.view.View();
    host.add(row);
    for(int i=0;i<n;i++)row.add(new android.view.View());
    SamsungBar b=new SamsungBar();
    bar.pkg="unrelated";b.update(bar,row);assert !b.active();
    bar.pkg=pkg;b.update(bar,row);b.update(bar,row);
    assert b.isCollapsed(host) && !row.isShown() && bar.isShown();
    assert b.owns(row.getChildAt(0));
    b.restore();assert row.isShown();
    android.view.ViewGroup outer=new android.view.ViewGroup();
    outer.add(host);b.update(bar,row);b.update(bar,row);
    assert b.isCollapsed(outer) && !row.isShown() && bar.isShown();
    b.restore();assert outer.isShown();
    android.view.View plate=new android.view.View();
    android.view.View search=new android.view.View();search.button=true;
    outer.add(plate);outer.add(search);
    android.graphics.drawable.Drawable bg=new android.graphics.drawable.Drawable();
    outer.setBackground(bg);outer.setForeground(bg);outer.setElevation(9);outer.setTranslationZ(2);
    b.update(bar,row);assert !plate.isShown() && search.isShown() && !host.isShown();
    assert outer.getBackground()==null && outer.getForeground()==null && outer.getElevation()==0;
    outer.setBackground(bg);plate.setVisibility(0);b.update(bar,row);
    assert !plate.isShown() && outer.getBackground()==null && outer.getTranslationZ()==0;
    b.restore();assert outer.getBackground()==bg && outer.getForeground()==bg && outer.getElevation()==9;
    assert outer.getTranslationZ()==2 && plate.isShown() && search.isShown();
    System.out.println(pkg+" outer capsule, sibling plate, rebind, Search and restore passed");
    host.add(bar);b.update(bar,row);
    assert b.isCollapsed(row) && bar.isShown() && host.isShown();
    b.update(bar,null);assert row.isShown() && !b.active();
    android.view.ViewGroup middle=new android.view.ViewGroup();
    host.children.remove(row);host.add(middle);middle.add(row);
    b.update(bar,row);assert b.isCollapsed(middle) && bar.isShown() && !row.isShown();
    b.restore();assert row.isShown();
    System.out.println(pkg+" GONE, nested replacement and restore passed");
 }
 static void projected(String pkg,int n,int id) {
    android.view.ViewGroup row=new android.view.ViewGroup(), frame=new android.view.ViewGroup();
    android.view.ViewGroup outer=new com.google.android.material.oneui.floatingactioncontainer.FloatingBottomLayout();
    android.view.View bar=new android.view.View(), bg=new com.google.android.material.oneui.floatingactioncontainer.SeslProjectionView();
    bar.pkg=pkg;frame.id=id;outer.id=id+1;outer.add(frame);frame.add(row);outer.add(bg);
    for(int i=0;i<n;i++)row.add(new android.view.View());
    SamsungBar b=new SamsungBar();
    b.update(bar,row);b.update(bar,row);
    assert b.isCollapsed(outer) && !bg.isShown() && bar.isShown();
    b.restore();assert bg.isShown();
    android.view.View button=new android.view.View();button.button=true;outer.add(button);
    b.update(bar,row);assert button.isShown() && !bg.isShown() && !row.isShown();
    bg.setVisibility(0);b.update(bar,row);assert !bg.isShown();
    b.restore();frame.id=5;b.update(bar,row);assert !b.active() && bg.isShown();
    System.out.println(pkg+" SESL projection isolation and action preservation passed");
 }
 static void leaf(String pkg,int n,int id) {
    com.google.android.material.oneui.floatingactioncontainer.FloatingBottomLayout root=new com.google.android.material.oneui.floatingactioncontainer.FloatingBottomLayout();
    android.view.ViewGroup row=new android.view.ViewGroup(), frame=new android.view.ViewGroup();
    android.view.View bar=new android.view.View();bar.pkg=pkg;root.id=id+1;frame.id=id;
    root.add(frame);frame.add(row);root.add(root.panel);root.add(bar);
    for(int i=0;i<n;i++)row.add(new android.view.View());
    SamsungBar b=new SamsungBar();
    b.sync(bar,row);
    assert root.panel.start.getVisibility()==8 && root.panel.end.isShown() && bar.isShown();
    root.panel.start.setVisibility(0);b.sync(bar,row);
    assert root.panel.start.getVisibility()==8 && root.panel.end.isShown();
    b.detach();assert root.panel.start.isShown() && row.isShown();
    System.out.println(pkg+" direct start projection, re-show and detach passed");
 }
 public static void main(String[] args){
    leaf("com.samsung.android.dialer",3,1);
    leaf("com.sec.android.app.clockpackage",4,3);
    leaf("com.sec.android.gallery3d",4,6);

    projected("com.samsung.android.dialer",3,1);
    projected("com.sec.android.app.clockpackage",4,3);

'''
for pkg,h,n in cases:
    emit(h,'class '+h.split('.')[-1]+' extends android.view.ViewGroup {}')
    test+=f'check("{pkg}",new {h}(),{n});\n'
emit('tabs.samsung321.Check',test+'}}')
src=Path('build321/SamsungBar.java').read_text()
assert 'setAlpha(' not in src
p=Path('mock/tabs/samsung321/SamsungBar.java')
p.write_text(src.split('    public int clip(')[0].replace('NavigationTabMotion motion','Object motion')+'}')
subprocess.run(['javac','-d','mockbin',*Path('mock').rglob('*.java')],check=True)
subprocess.run(['java','-ea','-cp','mockbin','tabs.samsung321.Check'],check=True)
