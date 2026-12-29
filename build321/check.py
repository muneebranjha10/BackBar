"""Run production row-management code against small Android view test doubles."""
from pathlib import Path
import subprocess
def emit(name,body):
    p=Path('mock')/(name.replace('.','/')+'.java')
    p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text('package '+name.rsplit('.',1)[0]+'; public '+body)
emit('android.graphics.drawable.Drawable','class Drawable {}')
emit('android.graphics.Path','class Path {}')
emit('android.animation.ValueAnimator','class ValueAnimator {}')
emit('android.view.View','''class View {
 public static final int VISIBLE=0,GONE=8;
 public String pkg;public ViewGroup parent;int visibility;
 public View getContext(){return this;}public String getPackageName(){return pkg;}
 public int getVisibility(){return visibility;}public void setVisibility(int a){visibility=a;}
 public View getParent(){return parent;}public boolean isAttachedToWindow(){return true;}
 public float getAlpha(){return 1;} public int getHeight(){return 120;}public int getWidth(){return 900;}
 public boolean isShown(){return visibility==0 && (parent==null||parent.isShown());}
 public float getElevation(){return 0;} public void setElevation(float f){}
 public android.graphics.drawable.Drawable getBackground(){return null;}
 public void setBackground(android.graphics.drawable.Drawable d){}
}''')
emit('android.view.ViewGroup','''class ViewGroup extends View {
 java.util.ArrayList<View> children=new java.util.ArrayList<>();
 public void add(View v){children.add(v);v.parent=this;}
 public int getChildCount(){return children.size();}
 public View getChildAt(int i){return children.get(i);}
}''')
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
    host.add(bar);b.update(bar,row);
    assert b.isCollapsed(row) && bar.isShown() && host.isShown();
    b.update(bar,null);assert row.isShown() && !b.active();
    System.out.println(pkg+" GONE, nested replacement and restore passed");
 }
 public static void main(String[] args){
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
