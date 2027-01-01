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
tool.write_text(tool.read_text().replace("'--version-code','89'","'--version-code','90'").replace("'--version-name','0.1.88'","'--version-name','0.1.89'"))
shutil.copy('stone.webp',main/'assets/stone.webp')
