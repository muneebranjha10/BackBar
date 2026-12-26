#!/usr/bin/env bash
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp -r LiquidTab-codigo/java "$tmp/sim"
cd "$tmp"
sed -i 's/final LtWaTalk talk=null/final LtWaTalk talk=new LtWaTalk()/' sim/stub/LtWaTape.java
sed -i 's/getParent(){return null;}/getParent(){return b->{};}/;s/postDelayed(Runnable r,long l){return true;}/postDelayed(Runnable r,long l){throw new AssertionError();}/' sim/stub/android/view/View.java
sed -i 's/static long uptimeMillis(){return 0;}/static long uptimeMillis(){return 1000;}/' sim/stub/android/os/SystemClock.java
sed -i 's/obtain(MotionEvent e){return null;}/obtain(MotionEvent e){return e;}/;s/public int getActionMasked(){return 0;}/public int a;public int getActionMasked(){return a;}/' sim/stub/android/view/MotionEvent.java
cat > sim/Test.java <<'JAVA'
import android.view.*;
class Test {
 static int calls;
 static void check(int expected,int... steps)throws Exception{
    calls=0;
    LtWaTape t=new LtWaTape();t.on=true;t.talk.d=1;
    View k=new View(null){
     public Object getTag(){return this;}
     public boolean performClick(){calls++;return false;}
     public boolean dispatchTouchEvent(MotionEvent e){throw new AssertionError();}
    };
    java.lang.reflect.Constructor<?> c=Class.forName("LtWaOnce$Zone").getDeclaredConstructors()[0];
    c.setAccessible(true);
    View v=(View)c.newInstance(null,t,k);
    MotionEvent e=new MotionEvent();
    for(int step:steps){e.a=step;v.onTouchEvent(e);}
    assert calls==expected:calls;
 }
 public static void main(String[] args)throws Exception{
  check(1,0,1);check(0,0,3);check(0,0,3,1);check(0,0,5,6,1);check(0,1);check(1,0,1,1);
  System.out.println("Six recording gesture regressions passed");
 }
}
JAVA
javac -source 8 -target 8 -nowarn -d sim/out $(find sim -name '*.java')
java -ea -cp sim/out Test
