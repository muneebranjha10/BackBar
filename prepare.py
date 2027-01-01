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
