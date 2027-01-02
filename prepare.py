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
tool.write_text(tool.read_text().replace("'--version-code','89'","'--version-code','91'").replace("'--version-name','0.1.88'","'--version-name','0.1.90'"))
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
# Isolated emulator overlay test.
Path("smoke.sh").write_text(r"""set -eu
adb(){ timeout 20s adb "$@"; }
trap 'adb logcat -d -b crash | head -50; adb logcat -d | grep -Ei "ANR in io.liquidshade|not responding|VerifyError|Focus.*Exception" |tail -20' EXIT
adb install xel-Cc-0.1.89.apk
adb shell wm size 1080x2340
adb shell wm density 380
adb shell am start -W -n io.liquidshade/settings.liquid.ControlSettings
sleep 4
adb shell input keyevent HOME
adb shell settings put secure enabled_accessibility_services io.liquidshade/io.liquidshade.overlay.ShadeService
adb shell settings put secure accessibility_enabled 1
sleep 5
inspect(){
 adb shell dumpsys window windows |grep -B4 -A16 CREATE_ACCESSIBILITY_OVERLAY |head -48
 adb shell uiautomator dump /sdcard/$1.xml || true
 adb exec-out cat /sdcard/$1.xml >panel.xml || true
 grep -oE '(text|content-desc)="[^"]+"' panel.xml|head -32
}
inspect before
for duration in 50 480 15; do
  echo "Swipe duration $duration"
  adb shell input swipe 960 6 950 990 "$duration"
  sleep 3
  inspect after$duration
    python3 - <<'PROBE'
import subprocess,re,xml.etree.ElementTree as E
nodes=list(E.fromstring(open('panel.xml').read() or '<empty/>').iter('node'))
for n in nodes:
    label=n.get('text') or n.get('content-desc')
    if label: print('PANEL',label[:65],n.get('bounds'))
for n in nodes:
    if 'focus' in ((n.get('text') or '')+' '+(n.get('content-desc') or '')).lower() and n.get('package')=='io.liquidshade':
        x,y,r,b=map(int,re.findall('[0-9]+',n.get('bounds')))
        print('TAPPING FOCUS',x,y,r,b)
        subprocess.run(['adb','shell','input','tap',str((x+r)//2),str((y+b)//2)],check=True)
        break
PROBE
  sleep 3
  inspect focus$duration
  adb shell pidof io.liquidshade
  adb shell input keyevent 4
  sleep 1
  adb shell input swipe 480 2200 480 160 190
  sleep 1
done
adb shell am start -W -n io.liquidshade/io.liquidshade.MainActivity --es screen preview || true
sleep 4
inspect preview
    python3 - <<'PROBE'
import subprocess,re,xml.etree.ElementTree as E
nodes=list(E.parse('panel.xml').iter('node'))
for n in nodes:
    label=n.get('text') or n.get('content-desc')
    if label: print('PANEL',label[:65],n.get('bounds'))
for n in nodes:
    if 'focus' in ((n.get('text') or '')+' '+(n.get('content-desc') or '')).lower() and n.get('package')=='io.liquidshade':
        x,y,r,b=map(int,re.findall('[0-9]+',n.get('bounds')))
        print('TAPPING FOCUS',x,y,r,b)
        subprocess.run(['adb','shell','input','tap',str((x+r)//2),str((y+b)//2)],check=True)
        break
PROBE
sleep 3
inspect final
adb shell pidof io.liquidshade
test -z "$(adb logcat -b crash -d | grep 'FATAL EXCEPTION' || true)"
""")
