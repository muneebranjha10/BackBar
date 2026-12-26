#!/usr/bin/env bash
# Compile the production resolver without rewriting class-name tests.
set -euo pipefail
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
cp NativeTabs.java "$out/"
cd "$out"
cat >AccessibilityManager.java <<'JAVA'
package android.view.accessibility; public class AccessibilityManager {public boolean isTouchExplorationEnabled(){return false;}}
JAVA
cat >Check.java <<'JAVA'
package tabs;
import android.view.*;
class Check {
 static void gallery(){
  ViewGroup root=new ViewGroup(),host=new com.samsung.android.gallery.widget.bottom.BottomTabLayout(),row=new ViewGroup();
  root.h=800;root.y=0;root.add(host);host.add(row);
  for(int i=0;i<4;i++){View v=new View();v.w=90;v.x=270-i*90;row.add(v);}
  assert NativeTabs.find(root,false)==row;
  for(int i=0;i<4;i++){
    assert NativeTabs.tap(row,i,4);
    assert row.getChildAt(3-i).clicks==1;
  }
  assert !NativeTabs.tap(row,-1,4) && !NativeTabs.tap(row,1,5);
  row.y=300;assert NativeTabs.find(root,false)==null;
  row.y=744;row.shown=false;assert NativeTabs.find(root,false)==null;
  System.out.println("Gallery layout and tap tests passed");
 }
 public static void main(String[] args) {
  gallery();
 for(int n:new int[]{3,4}) for(boolean rtl:new boolean[]{false,true}){
  ViewGroup root=new ViewGroup(),host=n==3?new com.samsung.android.dialer.tab.view.TabLayout():new com.sec.android.app.clockpackage.common.view.ClockTabLayout(),row=new ViewGroup();
  root.h=800;root.y=0;root.add(host);host.add(row);host.total=n;
  for(int i=0;i<n;i++){View tab=new View();tab.w=360/n;tab.x=(rtl?n-1-i:i)*tab.w;row.add(tab);}
  assert NativeTabs.findSamsung(root,n)==row;
  assert NativeTabs.findSamsung(root,7-n)==null;
  for(int i=0;i<n;i++){
   host.selected=i;int pos=rtl?n-1-i:i;
   assert NativeTabs.selectedSamsung(row,n)==pos;
   assert NativeTabs.tap(row,pos,n);
   assert row.getChildAt(i).clicks==1;
  }
  row.attached=false;assert !NativeTabs.tap(row,0,n);row.attached=true;
  row.enabled=false;assert !NativeTabs.tap(row,0,n);row.enabled=true;
  row.getChildAt(0).x=row.getChildAt(1).x;
  assert NativeTabs.findSamsung(root,n)==null;
  assert !NativeTabs.tap(row,rtl?n-2:0,n);
  row.getChildAt(0).x=rtl?(n-1)*360/n:0;
  host.selected=-1;assert NativeTabs.findSamsung(root,n)==null;
  host.selected=0;host.total++;assert NativeTabs.findSamsung(root,n)==null;
  host.total=n;host.enabled=false;assert !NativeTabs.tap(row,0,n);
  System.out.println("passed "+n+" rtl="+rtl);
 }
 }
}
JAVA
cat >ClockTabLayout.java <<'JAVA'
package com.sec.android.app.clockpackage.common.view; public class ClockTabLayout extends android.view.ViewGroup {}
JAVA
cat >GalleryGlass.java <<'JAVA'
package tabs; import android.view.*; class GalleryGlass {static void hideIndicators(ViewGroup g){} static boolean select(ViewGroup g,View c){return c.performClick();}}
JAVA
cat >TabLayout.java <<'JAVA'
package com.samsung.android.dialer.tab.view; public class TabLayout extends android.view.ViewGroup {}
JAVA
cat >TextView.java <<'JAVA'
package android.widget; public class TextView extends android.view.View {public CharSequence getText(){return null;}}
JAVA
cat >View.java <<'JAVA'
package android.view;
public class View {
 public static final int VISIBLE=0;
 public int w=360,h=56,x,y=744,clicks;
 public boolean enabled=true,attached=true,shown=true;
 public ViewGroup parent;
 public int getWidth(){return w;} public int getHeight(){return h;}
 public boolean isShown(){return shown;} public boolean isAttachedToWindow(){return attached;}
 public boolean isHardwareAccelerated(){return true;}
 public boolean isEnabled(){return enabled;} public boolean isSelected(){return false;}
 public boolean isActivated(){return false;} public int getVisibility(){return 0;}
 public boolean isClickable(){return true;} public boolean hasOnClickListeners(){return true;}
 public boolean performClick(){clicks++;return true;} public float getX(){return x;}
 public CharSequence getContentDescription(){return null;}
 public ViewGroup getParent(){return parent;}
 public void postInvalidateDelayed(long t){}
 public View findViewById(int id){return null;}
 public View getResources(){return this;} public View getDisplayMetrics(){return this;}
 public float density=1; public View getContext(){return this;}
 public <T> T getSystemService(Class<T> c){return null;}
 public void getLocationInWindow(int[] xy){xy[1]=y;}
}
JAVA
cat >ViewGroup.java <<'JAVA'
package android.view;
public class ViewGroup extends View {
 public java.util.List<View> items=new java.util.ArrayList<>();
 public int getChildCount(){return items.size();}
 public View getChildAt(int i){return i<items.size()?items.get(i):null;}
 public void add(View v){v.parent=this;items.add(v);}
 public int selected=0,total;
 public int getTabCount(){return total;} public int getSelectedTabPosition(){return selected;}
}
JAVA
echo 'package com.samsung.android.gallery.widget.bottom; public class BottomTabLayout extends android.view.ViewGroup {}' >BottomTabLayout.java
javac -d . *.java
java -ea tabs.Check
