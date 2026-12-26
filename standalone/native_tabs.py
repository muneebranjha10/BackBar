"""Add native Gallery support to the shared glass renderer."""
import re
import json, shutil

def install(d):
    a='io/github/offlineglass/hook/adapters/'
    reg=(d/a/'TargetAdapterRegistry.smali').read_text()
    spec=(d/'o83.smali').read_text()
    if 'samsung_gallery/NativeAdapter' in reg:
        raise RuntimeError('Expected clean adapter registry')
    assert 'filled-new-array/range {v1 .. v52}' in spec and 'filled-new-array/range {v1 .. v41}' in reg

    for i,(key,name,pkg,act,alt,ids,labels) in enumerate([
    ('samsung_gallery','Gallery','com.sec.android.gallery3d','com.samsung.android.gallery.app.activity.GalleryActivity','com.sec.android.gallery3d.app.GalleryActivity',['tab_layout','tab_layout_floating_container'],['Pictures','Albums','Collections','Menu','Search']),
    ]):
     path=d/a/key
     path.mkdir(exist_ok=True)
     cls='L'+a+key+'/NativeAdapter;'
     s=(d/a/'mi_community/TargetSpecKt.smali').read_text().replace('/mi_community/','/'+key+'/')
     vals=iter([act,alt,*ids,'BottomTabLayout',act.split('.')[-1],'FloatingBottomLayout',*labels,key,pkg,name])
     s=re.sub(r'const-string (v\d+), ".*?"',lambda m:'const-string '+m[1]+', '+json.dumps(next(vals)),s)
     s=s.replace('Ls1;->d:','Ls1;->e:').replace('const v1, -0x9700','const v1, -0xff7756')
     if not i:s=s.replace('invoke-direct {v11, v12, v12, v13}', 'const/4 v15, 0x3\n    invoke-direct {v11, v15, v12, v13}')
     else:s=s.replace('invoke-direct {v11, v12, v12, v13}', 'const/4 v15, 0x4\n    invoke-direct {v11, v15, v12, v13}')
     (path/'TargetSpecKt.smali').write_text(s)
     s=(d/a/'mi_community/HookSignalsKt.smali').read_text().replace('/mi_community/','/'+key+'/').replace('com.xiaomi.vipaccount.ui.home.page.HomeFrameActivity',act).replace('com.xiaomi.vipaccount.ui.widget.tab.BottomNavView',alt).replace('onAttachedToWindow','onStart').replace('updateSelectedItemPos','onResume').replace('bindData','onCreate').replace('setSelectedItemPos','onConfigurationChanged')
     (path/'HookSignalsKt.smali').write_text(s)
     # Samsung draws its own selected pill inside the source. Composite tab
     # artwork above the moving glass so labels aren't sampled by its rim.
     options = ''
     if key == 'samsung_gallery':
         options += """
    .method public getNativeSelectionReliable()Ljava/lang/Boolean;
     .locals 1
     sget-object v0, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;
     return-object v0
    .end method
"""
         for getter, value in [('ClearSourceSelectionSurfaces',1),
                               ('ForegroundNavigationOverSelection',1),
                               ('DrawsNavigationInOptics',0),
                               ('UsesNavigationOpticalMix',0),
                               ('SkipNavigationSnapshot',1), ('RefreshOpticsOnBarShow',1), ('RecheckNavigationBindingOnLayout',1)]:
             options += f"""
    .method public get{getter}()Z
     .locals 1
     const/4 v0, 0x{value}
     return v0
    .end method
"""
     (path/'NativeAdapter.smali').write_text(f'''.class public final {cls}
    .super Ljava/lang/Object;
    .implements L{a}TargetAdapter;
    .field public static final INSTANCE:{cls}
    .method static constructor <clinit>()V
     .locals 1
     new-instance v0, {cls}
     invoke-direct {{v0}}, {cls}-><init>()V
     sput-object v0, {cls}->INSTANCE:{cls}
     return-void
    .end method
    .method private constructor <init>()V
     .locals 0
     invoke-direct {{p0}}, Ljava/lang/Object;-><init>()V
     return-void
    .end method
    .method public getKey()Ljava/lang/String;
     .locals 1
     const-string v0, "{key}"
     return-object v0
    .end method
    {options}
    .method public getOwnsNavigationFinding()Z
     .locals 1
     const/4 v0, 0x1
     return v0
    .end method
    .method public findNavigation(Landroid/view/View;Ln83;)Lio/github/offlineglass/hook/NavigationCandidate;
     .locals 4
     const/4 v0, 0x{i}
     invoke-static {{p1,v0}}, Ltabs/NativeTabs;->find(Landroid/view/View;Z)Landroid/view/ViewGroup;
     move-result-object v1
     const/4 v0, 0x0
     if-eqz v1, :end
     invoke-static {{v1}}, Ltabs/NativeTabs;->count(Landroid/view/ViewGroup;)I
     move-result v2
     const/16 v3, 0x64
     new-instance v0, Lio/github/offlineglass/hook/NavigationCandidate;
     invoke-direct {{v0,v1,v2,v3}}, Lio/github/offlineglass/hook/NavigationCandidate;-><init>(Landroid/view/ViewGroup;II)V
     :end
     return-object v0
    .end method
    .method public dispatchNavigationTap(Landroid/view/ViewGroup;II)Z
     .locals 1
     const/4 v0, 0x0
     if-eqz p1, :end
     invoke-static {{p1,p2,p3}}, Ltabs/NativeTabs;->tap(Landroid/view/ViewGroup;II)Z
     move-result v0
     :end
     return v0
    .end method
    ''')
    # Keep contiguous registers and array sizes; Gallery takes the removed entry.
    assert reg.count('/facebook/FacebookAdapter;')==2
    assert spec.count('/facebook/TargetSpecKt;')==1
    (d/'o83.smali').write_text(spec.replace('/facebook/TargetSpecKt;', '/samsung_gallery/TargetSpecKt;'))
    (d/a/'TargetAdapterRegistry.smali').write_text(reg.replace('/facebook/FacebookAdapter;', '/samsung_gallery/NativeAdapter;'))
    for source in (d,d.parent/'smali_classes2'):
        folder=source/a/'facebook'
        if folder.is_dir(): shutil.rmtree(folder)
    # Remove the obsolete version pair from the app compatibility table.
    table=d/'kb.smali'
    code=table.read_text()
    pos=code.index('const-string v3, "com.facebook.katana"')
    start=code.rindex('    new-instance v1, Lrb2;',0,pos)
    end=code.index('    new-instance v0, Lrb2;',pos)
    assert 'move-object/from16 v41, v0' in code[start:end]
    code=code[:start]+'    move-object/from16 v41, v0\n'+code[end:]
    for old,new in [('v42, v1',''),('v40, v42',''),('v42, v44',''),('v41, v43','v40, v43'),('v43, v0','v41, v44\n    move-object/from16 v42, v0')]:
        instr='    move-object/from16 '+old+'\n'
        assert code.count(instr)==(2 if old=="v43, v0" else 1)
        if old=="v43, v0":
            code=code[:code.rindex(instr)]+ "    move-object/from16 "+new+"\n"+code[code.rindex(instr)+len(instr):]
            continue
        code=code.replace(instr,('    move-object/from16 '+new+'\n') if new else '')
    table.write_text(code.replace('filled-new-array/range {v1 .. v43}, [Lrb2;', 'filled-new-array/range {v1 .. v42}, [Lrb2;'))
    patch_gallery_selection(d)
    import return_fix
    return_fix.install(d)

def patch_gallery_selection(d):
    host=d/'io/github/offlineglass/hook/GlassHostLayout.smali'
    code=host.read_text()
    cls='Lio/github/offlineglass/hook/GlassHostLayout;'
    def inject(signature, locals_count, body):
        nonlocal code
        anchor='.method private final '+signature+'\n    .locals '+str(locals_count)+'\n'
        assert code.count(anchor)==1 and body not in code
        code=code.replace(anchor,anchor+body)
    inject('resolveSelectedFromViewState()Ljava/lang/Integer;',12,f"""
    invoke-direct {{p0}}, {cls}->getTargetAdapter()Lio/github/offlineglass/hook/adapters/TargetAdapter;
    move-result-object v0
    instance-of v0, v0, Lio/github/offlineglass/hook/adapters/samsung_gallery/NativeAdapter;
    if-eqz v0, :original_resolution
    iget-boolean v0, p0, {cls}->touching:Z
    if-nez v0, :original_resolution
    iget-object v0, p0, {cls}->navigationSource:Landroid/view/ViewGroup;
    iget v1, p0, {cls}->slotCount:I
    invoke-static {{v0,v1}}, Ltabs/GalleryGlass;->selected(Landroid/view/ViewGroup;I)Ljava/lang/Integer;
    move-result-object v0
    if-eqz v0, :original_resolution
    return-object v0
    :original_resolution
""")
    # A single delayed redraw uses the current row, never an old target index.
    inject('afterNativeNavigationClick()V',5,f"""
    const-string v0, "com.sec.android.gallery3d"
    invoke-static {{p0,v0}}, Lwi;->z({cls}Ljava/lang/String;)Z
    move-result v0
    if-eqz v0, :original_refresh
    const-wide/16 v0, 0x1f4
    invoke-virtual {{p0,v0,v1}}, Landroid/view/View;->postInvalidateDelayed(J)V
    :original_refresh
""")
    host.write_text(code)
