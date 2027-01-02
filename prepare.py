from pathlib import Path
import shutil
main=Path('LiquidShade/app/src/main')
shutil.copy('SettingsFactory.java',main/'java/io/liquidshade/')
shutil.copy(next(Path('sample/build/outputs/apk/release').glob('*.apk')), main/'assets/settings-ui.apk')
manifest=main/'AndroidManifest.xml'
s=manifest.read_text().replace('androidx.core.app.CoreComponentFactory','io.liquidshade.SettingsFactory')
start=s.index('            <intent-filter>\n                <action android:name="android.intent.action.MAIN"')
s=s[:start]+'''        </activity>
        <activity android:exported="true" android:name="settings.liquid.ControlSettings" android:theme="@android:style/Theme.Material.Light.NoActionBar">
'''+s[start:]
manifest.write_text(s)
import zipfile
with zipfile.ZipFile(main/'assets/settings-ui.apk') as z:
    for name in z.namelist():
        if name.startswith('lib/') and name.endswith('.so'):
            path=main/'jniLibs'/name[4:]
            path.parent.mkdir(exist_ok=True,parents=True)
            path.write_bytes(z.read(name))
# Route into the existing engine for the original panel preview and pairing dialogs.
def patch(owner,before,after):
    p=main/'smali'/f'{owner}.smali'
    t=p.read_text()
    assert t.count(before)==1,(owner,before)
    p.write_text(t.replace(before,after))
hook='invoke-super {p0, p1}, Lb/k;->onCreate(Landroid/os/Bundle;)V'
patch('io/liquidshade/MainActivity',hook,hook+'''
    invoke-static {p0}, Lio/liquidshade/SettingsFactory;->route(Landroid/app/Activity;)V''')
hook=':pswitch_c\n    sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;'
patch('w6/zi',hook,':pswitch_c\n    invoke-static {}, Lio/liquidshade/SettingsFactory;->pairing()Ljava/lang/Boolean;\n    move-result-object v0')
hook='invoke-direct {v6, v4, v2}, Lw6/yp;-><init>(Lb8/w;Lq7/l;)V'
patch('w6/hm',hook,hook+'''
    invoke-static {}, Lio/liquidshade/SettingsFactory;->preview()Z
    move-result v7
    if-eqz v7, :skip_demo
    sget-object v7, Lw6/lp;->g:Lw6/lp;
    const/4 v8, 0x0
    invoke-virtual {v6, v7, v8}, Lw6/yp;->l(Lw6/lp;Z)V
    :skip_demo''')
# A preview or permission sheet returns to the themed settings on dismissal.
hook='invoke-static {v1, v0, v9, v2}, Lv6/zc;->a(Li1/p;Le1/e;Lw0/r;I)V'
patch('w6/hm',hook,'''invoke-static {}, Lio/liquidshade/SettingsFactory;->child()Z
    move-result v3
    if-nez v3, :skip_original_home
    '''+hook+'''
    :skip_original_home''')
p=main/'smali/w6/hm.smali'
lines=p.read_text().splitlines(True)
i=next(i for i,l in enumerate(lines) if 'if-eqz v0, :cond_2e' in l)
lines.insert(i,'    invoke-static {v0}, Lio/liquidshade/SettingsFactory;->previewState(Ljava/lang/Object;)V\n')
p.write_text(''.join(lines))
hook=':pswitch_b\n    iget-object v0, p0, Lw6/lf;->e:Lw0/w0;'
patch('w6/lf',hook,':pswitch_b\n    invoke-static {}, Lio/liquidshade/SettingsFactory;->closePairing()V\n    iget-object v0, p0, Lw6/lf;->e:Lw0/w0;')
# The retired wallpaper depth editor was the sole client of the TFLite models.
for lib in (main/'jniLibs').glob('*/libtensorflowlite_jni.so'):
    lib.unlink()
# Keep native libraries in the host, without a second copy in the UI container.
inner=main/'assets/settings-ui.apk'
with zipfile.ZipFile(inner) as inp, zipfile.ZipFile(inner.with_suffix('.tmp'),'w') as out:
    for item in inp.infolist():
        if not item.filename.startswith('lib/'):
            out.writestr(item, inp.read(item))
inner.with_suffix('.tmp').replace(inner)
import re
for path in (main/'res').glob('values*/strings.xml'):
    text=path.read_text()
    text=re.sub(r'(<string name="app_name">).*?(</string>)',r'\1xel Cc\2',text)
    path.write_text(text.replace('Liquid Shade','xel Cc'))
manifest.write_text(manifest.read_text().replace('Theme.Material.Light.NoActionBar','Theme.Material.NoActionBar'))
tool=Path('LiquidShade/tools/build.py')
tool.write_text(tool.read_text().replace("'--version-code','89'","'--version-code','95'").replace("'--version-name','0.1.88'","'--version-name','0.1.94'"))
shutil.copy('stone.webp',main/'assets/stone.webp')

# The last sample can be delivered only on UP, especially for a short flick.
# Use the regular drag pipeline so disabled regions and service state still apply.
(main/'java/io/liquidshade/EdgePull.java').write_text("""package io.liquidshade;
import android.view.MotionEvent;
import android.view.View;
public final class EdgePull {
    public static boolean down(MotionEvent e, float x, float y, float density) {
        float dy = e.getRawY() - y;
        return e.getPointerCount() == 1 && dy >= 6f * density && dy > Math.abs(e.getRawX() - x);
    }
    public static void finish(View.OnTouchListener listener, View view, MotionEvent up) {
        MotionEvent move = MotionEvent.obtainNoHistory(up);
        try {
            move.setAction(MotionEvent.ACTION_MOVE);
            listener.onTouch(view, move);
        } finally { move.recycle(); }
    }
}
""")
p=main/'smali/z6/f.smali'
s=p.read_text()
i=s.index('    const/16 v3, 0x8',s.index('    :cond_2\n'))
j=s.index('    invoke-virtual {v10}, Lw6/yp;->k()',i)
s=s[:i]+"""    iget v2, v0, Lz6/f;->k:F
    iget v3, v0, Lz6/f;->l:F
    invoke-static {v1, v2, v3, v9}, Lio/liquidshade/EdgePull;->down(Landroid/view/MotionEvent;FFF)Z
    move-result v2
    if-eqz v2, :cond_5

"""+s[j:]
p.write_text(s)
hook='    :cond_6\n    iget-boolean v2, v0, Lz6/f;->d:Z'
patch('z6/f',hook,"""    :cond_6
    if-ne v2, v6, :regular_finish
    iget-boolean v2, v0, Lz6/f;->q:Z
    if-nez v2, :regular_finish
    iget-boolean v2, v0, Lz6/f;->o:Z
    if-nez v2, :already_dragging
    iget v11, v0, Lz6/f;->k:F
    iget v12, v0, Lz6/f;->l:F
    invoke-static {v1, v11, v12, v9}, Lio/liquidshade/EdgePull;->down(Landroid/view/MotionEvent;FFF)Z
    move-result v2
    if-eqz v2, :regular_finish
    goto :last_move
    :already_dragging
    invoke-virtual {v1}, Landroid/view/MotionEvent;->getRawY()F
    move-result v11
    iget v12, v0, Lz6/f;->m:F
    cmpl-float v2, v11, v12
    if-eqz v2, :regular_finish
    :last_move
    move-object/from16 v2, p1
    invoke-static {v0, v2, v1}, Lio/liquidshade/EdgePull;->finish(Landroid/view/View$OnTouchListener;Landroid/view/View;Landroid/view/MotionEvent;)V
    iget-boolean v2, v0, Lz6/f;->o:Z
    if-eqz v2, :regular_finish
    const/4 v2, 0x0
    goto/16 :cond_c
    :regular_finish
    iget-boolean v2, v0, Lz6/f;->d:Z""")

# Also handle system interception in portrait. Only a confirmed, short,
# single-pointer downward drag on an attached window qualifies.
patch('z6/f','    :regular_finish\n    iget-boolean v2, v0, Lz6/f;->d:Z','    :regular_finish\n    const/4 v2, 0x1')
patch('z6/f','const/high16 v11, 0x41a00000    # 20.0f','const/high16 v11, 0x41600000    # 14.0f')

Path("smoke.sh").write_text(r"""set -eu
cat > Snap.java <<'JAVA'
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
class Snap {
 public static void main(String[] args)throws Exception{
  var src=ImageIO.read(new File("snap.png"));
  var img=new BufferedImage(270,480,BufferedImage.TYPE_INT_RGB);
  var g=img.createGraphics();
  g.drawImage(src,0,0,270,480,null);
  g.dispose();
  ImageIO.write(img,"jpg",new File("snap.jpg"));
 }
}
JAVA
javac Snap.java
adb(){ timeout 20s adb "$@"; }
trap 'adb logcat -d -b crash |head -42; adb logcat -d | grep -Ei "ANR in io.liquidshade|not responding|VerifyError|Focus.*Exception" |tail -15' EXIT
adb install xel-Cc-0.1.89.apk
adb shell setprop debug.hwui.renderer skiagl
adb shell wm size 540x960
adb shell wm density 200
adb shell am start -W -n io.liquidshade/settings.liquid.ControlSettings
sleep 4
adb shell input keyevent HOME
adb shell settings put secure enabled_accessibility_services io.liquidshade/io.liquidshade.overlay.ShadeService
adb shell settings put secure accessibility_enabled 1
adb shell cmd notification allow_dnd io.liquidshade
sleep 5
snap(){
 echo "CHECK $1"
 adb shell dumpsys window windows | grep -A16 CREATE_ACCESSIBILITY_OVERLAY |grep 'Frames: parent' || true
 adb exec-out screencap -p > snap.png
 java Snap
 base64 -w 3000 snap.jpg |sed "s/^/SCREEN$1 /"
}
timeout 110s adb logcat -b crash >fault.log &
sleep 2
adb shell input swipe 262 865 262 90 350
sleep 2
snap drawer
adb shell input swipe 262 783 262 125 340
sleep 2
snap last
adb shell am start -W -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:io.liquidshade
sleep 2
snap info
adb shell input keyevent HOME
sleep 1
trap 'head -45 fault.log' EXIT
for duration in 50 480; do
  adb shell input swipe 485 5 480 455 "$duration"
  sleep 5
  snap "$duration"
  adb shell input swipe 255 900 255 85 220
  sleep 3
  snap closed$duration
  adb shell am send-trim-memory io.liquidshade HIDDEN || true
  sleep 3
done
adb shell pidof io.liquidshade
! grep -q 'FATAL EXCEPTION' fault.log
""")

# The Focus book and rule IDs are read via the same in-memory preferences.
# No caller consumes a disk success result. Publish now and persist asynchronously.
for owner,count in [('w6/gh',1),('w6/mk',2)]:
    p=main/'smali'/f'{owner}.smali'
    s=p.read_text()
    op='Landroid/content/SharedPreferences$Editor;->commit()Z'
    assert s.count(op)==count
    p.write_text(s.replace(op,op.replace('commit()Z','apply()V')))

# Remove the entire New Focus footer, including its click handler and semantics.
# Keep the parent layout's end node and the profile rows above it.
picker=main/'smali/w6/hl.smali'
s=picker.read_text()
start=s.index('    const v0, 0x7f11030c',s.index('.method public static final g(Lw6/nb;Lw6/af;FFFLw0/r;I)V'))
end=s.index('    goto :goto_21',start)
assert 'new-instance v2, Lw6/b7;' in s[start:end]
assert s[start:end].count('Lw0/r;->q(Z)V') == 2
picker.write_text(s[:start]+'''    const/4 v1, 0x1
    invoke-virtual {v6, v1}, Lw0/r;->q(Z)V
'''+s[end:])

# Centered stone artwork for normal launchers. Themed launchers tint an X mask.
import base64
res=main/'res'
(res/'drawable/night.xml').unlink()
(res/'drawable-nodpi').mkdir(exist_ok=True)
(res/'drawable-nodpi/night.webp').write_bytes(base64.b64decode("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"))
(res/'drawable/mark.xml').write_text('''<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
<path android:pathData="M37,37 L71,71 M71,37 L37,71" android:strokeColor="#FFFFFFFF" android:strokeWidth="12" android:strokeLineCap="round"/>
</vector>''')
for p in res.glob('mipmap-*/ic_launcher.xml'):
    p.write_text(p.read_text().replace('<foreground android:drawable="@drawable/mark"', '<foreground android:drawable="@android:color/transparent"'))
manifest.write_text(manifest.read_text().replace('android:icon="@mipmap/ic_launcher"', 'android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher"'))

# Prepare a bounded set of fresh effect instances after close. Never reuse
# mutable shader uniforms, textures, screenshots or view references.
(main/'java/io/liquidshade/PanelShaders.java').write_text("""package io.liquidshade;
import android.graphics.RuntimeShader;
import java.util.*;
import java.util.concurrent.*;
public final class PanelShaders {
    private static final Map<String,RuntimeShader> ready = new HashMap<>();
    private static final Set<String> used = new LinkedHashSet<>();
    private static boolean warming;
    private static int generation;
    public static RuntimeShader take(String source) {
        synchronized (ready) {
            if (used.size()<10 && source.length()<65536) used.add(source);
            RuntimeShader next = ready.remove(source);
            if (next!=null) return next;
        }
        return new RuntimeShader(source);
    }
    public static void closed() {
        final int token;
        final String[] sources;
        synchronized (ready) {
            if (warming || used.isEmpty()) return;
            sources=used.toArray(new String[0]);
            used.clear();
            token=generation;
            warming=true;
        }
        new Thread(new Runnable() {
            public void run() {
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                    for(String s:sources) {
                        synchronized(ready) {
                            if (token!=generation || ready.size()>=10) return;
                            if (ready.containsKey(s)) continue;
                        }
                        try {
                            RuntimeShader spare=new RuntimeShader(s);
                            synchronized(ready) {
                                if (token!=generation) return;
                                ready.put(s,spare);
                            }
                        } catch(RuntimeException ignored) {}
                    }
                } finally { synchronized(ready) { warming=false; } }
            }
        }, "XelGlass").start();
    }
    public static void trim(int level) {
        if(level==20) return;
        synchronized(ready) { generation++; used.clear(); ready.clear(); }
    }
}
""")
for owner in ['v6/d','v6/o0','w6/jt','w6/k3']:
    p=main/'smali'/f'{owner}.smali'
    s=p.read_text().replace('new-instance v0, Landroid/graphics/RuntimeShader;', 'nop')
    for arg in ['v1','p0']:
        s=s.replace('invoke-direct {v0, '+arg+'}, Landroid/graphics/RuntimeShader;-><init>(Ljava/lang/String;)V',
                    'invoke-static {'+arg+'}, Lio/liquidshade/PanelShaders;->take(Ljava/lang/String;)Landroid/graphics/RuntimeShader;\n    move-result-object v0')
    assert 'RuntimeShader;-><init>' not in s
    p.write_text(s)
hook='    invoke-virtual {p0, v2}, Lio/liquidshade/overlay/ShadeService;->o(Landroid/view/View;)V'
patch('io/liquidshade/overlay/ShadeService',hook,hook+'''
    if-eqz v2, :skip_prep
    sget v3, Landroid/os/Build$VERSION;->SDK_INT:I
    const/16 v1, 0x21
    if-lt v3, v1, :skip_prep
    invoke-static {}, Lio/liquidshade/PanelShaders;->closed()V
    :skip_prep
''')
patch("io/liquidshade/ShadeApp",".method public final onTrimMemory(I)V\n    .locals 1",".method public final onTrimMemory(I)V\n    .locals 2")
hook='    invoke-super {p0, p1}, Landroid/app/Application;->onTrimMemory(I)V'
patch('io/liquidshade/ShadeApp',hook,hook+'''
    sget v0, Landroid/os/Build$VERSION;->SDK_INT:I
    const/16 v1, 0x21
    if-lt v0, v1, :skip_trim
    invoke-static {p1}, Lio/liquidshade/PanelShaders;->trim(I)V
    :skip_trim
''')
