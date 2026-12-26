"""Add native Gallery and Snapchat sources to the shared glass renderer."""
import re
import json

def install(d):
    a='io/github/offlineglass/hook/adapters/'
    reg=(d/a/'TargetAdapterRegistry.smali').read_text().replace('.locals 42','.locals 44')
    spec=(d/'o83.smali').read_text().replace('.locals 53','.locals 55')
    if 'samsung_gallery/NativeAdapter' in reg or 'snapchat/NativeAdapter' in reg:
        raise RuntimeError('Expected clean adapter registry')
    assert 'filled-new-array/range {v1 .. v52}' in spec and 'filled-new-array/range {v1 .. v41}' in reg
    newreg=newspec=''
    for i,(key,name,pkg,act,alt,ids,labels) in enumerate([
    ('samsung_gallery','Gallery','com.sec.android.gallery3d','com.samsung.android.gallery.app.activity.GalleryActivity','com.sec.android.gallery3d.app.GalleryActivity',['tab_layout','tab_layout_floating_container'],['Pictures','Albums','Collections','Menu','Search']),
    ('snapchat','Snapchat','com.snapchat.android','com.snap.mushroom.MainActivity','com.snap.catalina.core.CatalinaActivity',['navigation_bar','nav_bar_tab'],['Map','Chat','Camera','Stories','Spotlight'])]):
     path=d/a/key
     path.mkdir(exist_ok=True)
     cls='L'+a+key+'/NativeAdapter;'
     newreg+=f'    sget-object v{42+i}, {cls}->INSTANCE:{cls}\n'
     newspec+=f'    invoke-static {{}}, L{a}{key}/TargetSpecKt;->getTargetSpec()Ln83;\n    move-result-object v{53+i}\n'
     s=(d/a/'mi_community/TargetSpecKt.smali').read_text().replace('/mi_community/','/'+key+'/')
     vals=iter([act,alt,*ids,'HovaNavView' if i else 'BottomTabLayout',act.split('.')[-1],'HovaNavIconContainerView' if i else 'FloatingBottomLayout',*labels,key,pkg,name])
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
         for getter, value in [('ClearSourceSelectionSurfaces',1),
                               ('ForegroundNavigationOverSelection',1),
                               ('DrawsNavigationInOptics',0),
                               ('UsesNavigationOpticalMix',0),
                               ('RecheckNavigationBindingOnLayout',1)]:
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
    (d/'o83.smali').write_text(spec.replace('    filled-new-array/range {v1 .. v52}',newspec+'    filled-new-array/range {v1 .. v54}'))
    (d/a/'TargetAdapterRegistry.smali').write_text(reg.replace('    filled-new-array/range {v1 .. v41}',newreg+'    filled-new-array/range {v1 .. v43}'))
