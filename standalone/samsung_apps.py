"""Port LiquidBar SamsungTabs host contracts into the standalone adapter registry."""
import json
import re

APPS = [
    ('samsung_phone','Phone','com.samsung.android.dialer','.tab.view.TabLayout',
     ['Keypad','Recents','Contacts']),
    ('samsung_clock','Clock','com.sec.android.app.clockpackage','.common.view.ClockTabLayout',
     ['Alarm','World clock','Stopwatch','Timer']),
]
BASE='io/github/offlineglass/hook/adapters/'

def extend(path,last,entries):
    text=path.read_text()
    old=f'    filled-new-array/range {{v1 .. v{last}}},'
    assert text.count(old)==1 and f'.locals {last+1}\n' in text
    text=text.replace(f'.locals {last+1}\n',f'.locals {last+3}\n',1)
    path.write_text(text.replace(old,'\n'.join(entries)+'\n'+old.replace(str(last),str(last+2))))

def install(d):
    folder=d/BASE
    gallery=folder/'samsung_gallery'
    specs=[]
    registry=[]
    for i,(key,name,pkg,suffix,labels) in enumerate(APPS):
        host=pkg+suffix
        target=folder/key
        target.mkdir()
        def clone(file):
            return (gallery/file).read_text().replace('samsung_gallery',key)
        # Match the exact Samsung view class, independent of regional activity names.
        spec=clone('TargetSpecKt.smali')
        start=spec.index('    const-string v1, "com.samsung.android.gallery')
        end=spec.index('    const-string v1, "tab_layout"',start)
        spec=spec[:start]+'''    invoke-static {}, Ljava/util/Collections;->emptySet()Ljava/util/Set;
    move-result-object v5
''' +spec[end:]
        spec=spec.replace('com.sec.android.gallery3d',pkg).replace('"Gallery"',json.dumps(name))
        spec=spec.replace('"BottomTabLayout"',json.dumps(host)).replace('"GalleryActivity"',json.dumps(host.split('.')[-1])).replace('"FloatingBottomLayout"','"SlidingTabIndicator"')
        regs=['v1','v2','v3','v8','v9']
        for reg,old,label in zip(regs,['Pictures','Albums','Collections','Menu','Search'],labels+['']*2):
            line=f'    const-string {reg}, "{old}"'
            assert line in spec
            spec=spec.replace(line,f'    const-string {reg}, "{label}"' if label else '')
        array='filled-new-array {v1, v2, v3, v8, v9}'
        assert spec.count(array)==2
        spec=spec.replace(array,'filled-new-array {'+', '.join(regs[:len(labels)])+'}')
        spec=spec.replace('const/4 v12, 0x5',f'const/4 v12, 0x{len(labels)}').replace('const/4 v15, 0x3',f'const/4 v15, 0x{len(labels)}')
        (target/'TargetSpecKt.smali').write_text(spec)
        signals=clone('HookSignalsKt.smali')
        start=signals.index('    const-string v1,')
        end=signals.index('    filled-new-array {v3,',start)
        signals=signals[:start]+'''    const-string v1, "selectTab"
    const-string v2, "onLayout"
    const-string v3, "onAttachedToWindow"
    const-string v4, "onSizeChanged"
''' + signals[end:]
        signals=re.sub('const-string v2, "com.sec.android.gallery3d.app.GalleryActivity"',f'const-string v2, "{host}"',signals)
        start=signals.index('    new-instance v1, Lwv0;')
        end=signals.index('    move-result-object v0',start)
        signals=signals[:start]+'''    filled-new-array {v0}, [Lwv0;
'''+signals[end:]
        assert host in signals and 'gallery' not in signals.lower()
        (target/'HookSignalsKt.smali').write_text(signals)
        adapter=clone('NativeAdapter.smali')
        adapter=adapter.replace('const/4 v0, 0x0\n     invoke-static {p1,v0}',f'const/4 v0, 0x{i+3}\n     invoke-static {{p1,v0}}')
        adapter=adapter.replace('->find(Landroid/view/View;Z)','->findSamsung(Landroid/view/View;I)')
        assert f'const/4 v0, 0x{i+3}' in adapter
        (target/'NativeAdapter.smali').write_text(adapter)
        specs.append(f'    invoke-static {{}}, L{BASE}{key}/TargetSpecKt;->getTargetSpec()Ln83;\n    move-result-object v{53+i}')
        cls=f'L{BASE}{key}/NativeAdapter;'
        registry.append(f'    sget-object v{42+i}, {cls}->INSTANCE:{cls}')
    extend(d/'o83.smali',52,specs)
    extend(folder/'TargetAdapterRegistry.smali',41,registry)
    path=folder.parent/'GlassHostLayout.smali'
    text=path.read_text()
    anchor='    if-eqz v0, :original_resolution'
    assert text.count(anchor)==2
    # Prefer host selection for migrated tabs, except during an active drag.
    text=text.replace(anchor,'''    if-nez v0, :gallery_resolve
    invoke-direct {p0}, Lio/github/offlineglass/hook/GlassHostLayout;->getTargetAdapter()Lio/github/offlineglass/hook/adapters/TargetAdapter;
    move-result-object v0
    instance-of v1, v0, Lio/github/offlineglass/hook/adapters/samsung_phone/NativeAdapter;
    if-nez v1, :samsung_resolve
    instance-of v1, v0, Lio/github/offlineglass/hook/adapters/samsung_clock/NativeAdapter;
    if-eqz v1, :original_resolution
    :samsung_resolve
    iget-boolean v0, p0, Lio/github/offlineglass/hook/GlassHostLayout;->touching:Z
    if-nez v0, :original_resolution
    iget-object v0, p0, Lio/github/offlineglass/hook/GlassHostLayout;->navigationSource:Landroid/view/ViewGroup;
    iget v1, p0, Lio/github/offlineglass/hook/GlassHostLayout;->slotCount:I
    invoke-static {v0,v1}, Ltabs/NativeTabs;->selectedSamsung(Landroid/view/ViewGroup;I)Ljava/lang/Integer;
    move-result-object v0
    if-eqz v0, :original_resolution
    return-object v0
    :gallery_resolve''',1)
    path.write_text(text)
