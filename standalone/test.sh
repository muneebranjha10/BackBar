#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
sed '/^import android/d' NativeTabs.java > "$out/NativeTabs.java"
cat > "$out/Test.java" <<'JAVA'
package tabs;
import java.util.*;
class View {
 static final int VISIBLE=0;
 int x,y,visibility,w=60,h=50,taps,id;boolean click,selected;String title;
 View findViewById(int k){return id==k?this:null;}
 View getResources(){return this;}View getDisplayMetrics(){return this;}float density=1;
 float getX(){return x;}String getContentDescription(){return title;}int getVisibility(){return visibility;}
 boolean isShown(){return visibility==0;}boolean isActivated(){return false;}boolean isSelected(){return selected;}
 boolean isEnabled(){return true;}boolean hasOnClickListeners(){return false;}
 boolean isClickable(){return click;}boolean isAttachedToWindow(){return true;}
 int getWidth(){return w;}int getHeight(){return h;}boolean performClick(){taps++;return true;}
 void getLocationInWindow(int[] xy){xy[0]=x;xy[1]=y;}
}
class TextView extends View{String getText(){return title;}}
class ViewGroup extends View{
 List<View> list=new ArrayList<>();int getChildCount(){return list.size();}View getChildAt(int i){return list.get(i);}
 View findViewById(int k){if(k==id)return this;for(View v:list){View a=v.findViewById(k);if(a!=null)return a;}return null;}
}
class Test{
 public static void main(String[] args){
 for(boolean snap:new boolean[]{false,true}){
  ViewGroup root=new ViewGroup(),bar=new ViewGroup();
  root.h=810;root.w=440;bar.w=snap?400:200;bar.y=720;
  ViewGroup host=snap?new com.snap.hova.api.HovaNavView():new com.samsung.android.gallery.widget.bottom.BottomTabLayout();
  host.id=snap?0x7f0b0cfb:0x7f090920;host.w=bar.w;host.h=snap?810:56;
  root.list.add(host);
  if(snap){ViewGroup frame=new ViewGroup();frame.id=0x7f0b07ca;frame.w=440;frame.h=810;host.list.add(frame);host=frame;}
  host.list.add(bar);
  int n=snap?5:3;
  for(int i=0;i<n;i++){ViewGroup c=new ViewGroup();c.x=i*60;c.click=true;bar.list.add(0,c);}
  assert NativeTabs.find(root,snap)==bar;
  for(int i=0;i<n;i++){assert NativeTabs.tap(bar,i,n);assert bar.getChildAt(n-1-i).taps==1;}
  assert !NativeTabs.tap(bar,-1,n);assert !NativeTabs.tap(bar,1,n+1);
  bar.y=300;assert NativeTabs.find(root,snap)==null;
  bar.y=720;bar.visibility=8;assert NativeTabs.find(root,snap)==null;
  bar.visibility=0;bar.getChildAt(0).x=0;assert NativeTabs.find(root,snap)==null;
 }
 System.out.println("Native tab layout and tap checks passed");
 }
}
JAVA
sed -i 's/v.getClass().getName()/v.getClass().getSimpleName()/;s/return v.getClass().getSimpleName().equals(name);/return name.endsWith("."+v.getClass().getSimpleName());/' "$out/NativeTabs.java"
sed -i 's/com.snap.hova.api.HovaNavView/HovaNavView/g;s/com.samsung.android.gallery.widget.bottom.BottomTabLayout/BottomTabLayout/g' "$out/Test.java"
echo 'class HovaNavView extends ViewGroup{} class BottomTabLayout extends ViewGroup{}' >>"$out/Test.java"
javac -d "$out" "$out"/*.java
java -ea -cp "$out" tabs.Test
