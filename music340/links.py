"""Verify the new bytecode's links to actual module declarations, without Android stubs."""
from pathlib import Path
import re,subprocess,sys,tempfile,zipfile
def declarations(lines, wanted):
    classes={}
    keep=False
    for line in lines:
        if line.startswith('  Class descriptor'):
            cls=line.split("'")[1]
            keep=cls in wanted
            if keep: current=classes.setdefault(cls,{})
        elif keep:
            if line.startswith('      name '): name=line.split("'")[1]
            elif line.startswith('      type '): desc=line.split("'")[1]
            elif line.startswith('      access '): current[(name,desc)]=int(line.split(':')[1].strip().split()[0],16)
    return classes

pkg='Lio/github/offlineglass/hook/adapters/'
base=pkg+'TargetAdapter;'
state=pkg+'AppNavigationState;'
with tempfile.TemporaryDirectory() as d,zipfile.ZipFile(sys.argv[1]) as apk:
    work=Path(d)
    for n in ['classes.dex','classes2.dex','classes8.dex','classes9.dex']:
        (work/n).write_bytes(apk.read(n))
    extra=subprocess.check_output(['dexdump','-d',work/'classes9.dex'],text=True,errors='replace')
    names={'LMusicTabs;':base,'LMusicTabs$State;':state}
    public=declarations(extra.splitlines(),names)
    refs=set(re.findall(r'(L(?:SnapGlass|n83|s1|LtTabsFix|io/github/offlineglass/[^;]+);)\.([^: ]+):([^\s]+)',extra))
    needed={t[0] for t in refs}|{base,state}
    defs={}
    for n in ['classes.dex','classes2.dex','classes8.dex']:
        with subprocess.Popen(['dexdump',work/n],stdout=subprocess.PIPE,text=True,errors='replace') as p:
            defs.update(declarations(p.stdout,needed))
            assert p.wait()==0
    for c,m,t in sorted(refs):
        if c.endswith('GlassHostLayout;') and m in {'getHeight','getWidth'} and t=='()I': continue # inherited from View
        if c.endswith('GlassHostLayout;') and m in {'getAlpha','getGlobalVisibleRect','getResources','isShown','hasWindowFocus','isAttachedToWindow'}: continue
        flags=defs[c][(m,t)]
        assert flags&1 or (c in {'LSnapRow;','LLtTabsFix;'} and not flags&2),(c,m,t,flags)
    for cls,supertype in names.items():
        for key,flags in public[cls].items():
            if flags&1 and not flags&8 and key[0]!='<init>':
                if cls=='LMusicTabs$State;' and key==('onPreDraw','()Z'):
                    assert 'Landroid/view/ViewTreeObserver$OnPreDrawListener;' in extra
                    continue
                assert key in defs[supertype],(supertype,key)
        for key,flags in defs[supertype].items():
            if flags&1024: assert key in public[cls],('Unimplemented abstract method',supertype,key)
    print('Checked',len(refs),'module references plus adapter and state method signatures.')

    for required in ['getInsets:', 'setTranslationY:', 'retainNavigationWhenNativeRowHidden', 'liftForKeyboard:', 'addOnPreDrawListener:', 'removeOnPreDrawListener:', 'YouTubeTabsRenderer;.drawSlot:', 'YouTubePivotBinding;.<init>:', 'YouTubeAdapter;.opticalCaptureGeometry:', 'YouTubeAdapter;.opticalSurfaceLayout:', 'performClick:', 'getNavigationSource$app:']:
        assert required in extra, required
    for forbidden in ['Landroid/graphics/LinearGradient;', 'setOnTouchListener:', 'dispatchTouchEvent:', 'Landroid/view/WindowManager;', 'Labi/', 'Landroid/view/accessibility/', 'addView:', 'setOnClickListener:']:
        assert forbidden not in extra, forbidden
    print('Verified YouTube renderer calls, native tab click and absence of touch listeners, added views or gradient background')
