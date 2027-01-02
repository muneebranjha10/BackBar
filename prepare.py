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
tool.write_text(tool.read_text().replace("'--version-code','89'","'--version-code','94'").replace("'--version-name','0.1.88'","'--version-name','0.1.93'"))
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
for duration in 50 480 15; do
  adb shell input swipe 485 5 480 455 "$duration"
  sleep 6
  snap "$duration"
  if [ "$duration" = 50 ]; then
    adb shell input tap 194 503
    sleep 4
    snap word
    adb shell input tap 40 132
    sleep 2
  elif [ "$duration" = 480 ]; then
    adb shell input tap 137 503
    sleep 4
    snap moon
  fi
  adb shell input swipe 255 900 255 85 220
  sleep 3
  snap closed$duration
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

# Use a padded foreground with its own alpha silhouette for Android themed icons.
import base64
res=main/'res'
(res/'drawable/mark.xml').unlink()
(res/'drawable-nodpi').mkdir(exist_ok=True)
(res/'drawable-nodpi/mark.webp').write_bytes(base64.b64decode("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"))
(res/'drawable/night.xml').write_text('''<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <gradient android:startColor="#FF293141" android:centerColor="#FF10141C" android:endColor="#FF030406" android:angle="270" />
</shape>''')
manifest.write_text(manifest.read_text().replace('android:icon="@mipmap/ic_launcher"', 'android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher"'))
