"""Check the assembled module with the same apktool used by the build.

python3 standalone/verify_apk.py LiquidTab-codigo Liquid-Bar-Tabs.apk
"""
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

def audit_classes(d):
    import re
    definitions=set()
    used=set()
    methods=0
    fields=0
    for path in d.glob('smali*/**/*.smali'):
        text=path.read_text()
        cls=text.splitlines()[0].split()[-1]
        assert cls not in definitions, cls
        definitions.add(cls)
        members=set()
        for kind,sig in re.findall(r'(?m)^\.(method|field) (.+)$',text):
            key=(kind,sig.split(' = ')[0].split()[-1])
            assert key not in members,(cls,key)
            members.add(key)
            methods+=kind=='method'
            fields+=kind=='field'
        # Kotlin lambda descriptions contain pre-obfuscation names as strings.
        code=re.sub(r'(?m)^\s*const-string(?:/jumbo)? [^\n]+','',text)
        used.update(re.findall(r'L(?:io/github/offlineglass/|tabs/|LtWa)[\w/$]+;',code))
    print(len(definitions),'classes,',methods,'methods,',fields,'fields')
    assert not used-definitions, sorted(used-definitions)[:25]

def check_preview(home):
    import re
    chat=home.split('.method chat(Landroid/view/View;LLtWaHome$Look;)V')[1].split('.end method')[0]
    # Check assembled branch targets after baksmali has renamed all labels.
    lines=[x.strip() for x in chat.splitlines() if x.strip() and not x.strip().startswith('.')]
    guards=[i for i,line in enumerate(lines) if 'LLtWaHome;->CHAT:' in line]
    assert len(guards)==2
    for i,feature in zip(guards,['->SENDER:', '->two(']):
        assert lines[i-1]=='move-object/from16 v0, p2'
        assert lines[i+1].startswith('if-eq v0, v2, ')
        assert '->PICKING:' in lines[i+2] and lines[i+3].startswith('if-ne v0, v2, ')
        branch=lines.index(lines[i+1].split()[-1])
        assert branch==i+4 and lines[branch+1].startswith('goto')
        destination=lines.index(lines[branch+1].split()[-1])
        bypass='\n'.join(lines[branch+2:destination])
        assert feature in bypass
        if feature=='->two(':
            assert '->MESSAGE:' in bypass and '->FIRST_LINE:' in bypass
            assert '->line(Landroid/view/View;I)' in bypass
    print('Native chat and selection preview branches verified')

def check_direct_chat(hook,wa):
    def method(path,signature):
        text=path.read_text()
        assert text.count(signature)==1, signature
        return text.split(signature)[1].split('.end method')[0]
    resume=method(hook/'HookCoordinator.smali',
                  '.method public final declared-synchronized onActivityResumed(')
    assert resume.index('"com.whatsapp"') < resume.index('->resumeDirectChat(') < resume.index('->matchesActivity(')
    bridge=method(wa/'LtThreads.smali','.method public static resumeDirectChat(')
    calls=['->isFinishing()', '->isDestroyed()', '->getPackageName()', '->isConversation(',
           'HookConfigReader;->read(', 'Lkp0;->a:Z', '->watch(', '->getDecorView()',
           'LLtWaTalk;->of(', 'LLtWaText;->fix(', 'LLtWaTalk;->screen(']
    order=[bridge.index(call) for call in calls]
    assert order==sorted(order)
    assert '->setActivity(' not in bridge and '->getIntent(' not in bridge
    assert 'if-nez' in bridge[order[-3]:order[-2]]
    assert 'if-eqz' in bridge[order[5]:order[6]]
    talk=wa/'LtWaTalk.smali'
    match=method(talk,'.method static isConversation(')
    assert '"com.whatsapp.Conversation"' in match and '->getSuperclass()' in match
    screen=method(talk,'.method static screen(')
    assert screen.index('->isConversation(')<screen.index('->getTag(')<screen.index('->setTag(')<screen.index('->addOnPreDrawListener(')
    watch=method(wa/'LtWaText.smali','.method static watch(')
    assert watch.index('->watched:')<watch.index('->registerActivityLifecycleCallbacks(')
    print('Direct chat resume path and duplicate attachment guards verified')

def check_startup(hook):
    import re
    from startup import DELAYS
    code=(hook/'ScannerSession.smali').read_text()
    def body(signature):
        return code.split('.method '+signature)[1].split('.end method')[0]
    queue=body('public final scheduleScans()')
    delays=tuple(int(x,16) for x in re.findall(r'const-wide/16 v3, (0x[0-9a-f]+)',queue))
    assert delays==DELAYS and queue.count('->postDelayed(')==len(DELAYS)
    assert queue.index('->cancelPending(')<queue.index('->pendingScan:')<queue.index('->postDelayed(')
    assert '->removeCallbacks(' in body('private cancelPending(')
    assert '->cancelPending(' in body('public final dispose()')
    scan=body('private final scan()')
    assert scan.index('->isLaidOut()')<scan.index('NavigationFinder;->find(')<scan.index('GlassInstaller;->install(')<scan.index('->cancelPending(')
    layout=body('private static final scheduleScans$lambda$1(')
    assert layout.index('->firstLayoutPending:')<layout.index('->scan()')<layout.index('->fastUntil:')
    assert layout.count('0x30')==2 and '0x12c' in layout
    assert layout.index('->recoveryScanPending:')<layout.index('->earlyBudget:')<layout.index('->postDelayed(')
    assert '0x3e8' in layout and '0x136' in layout
    assert '->earlyBudget:I' in queue and '0x258' in queue
    print('Measured layout path, startup retries and callback cleanup verified')

def check(root, apk):
    with zipfile.ZipFile(apk) as z:
        assert z.testzip() is None
        assert '3.1.4'.encode('utf-16le') in z.read('AndroidManifest.xml')
        assert b'io.github.offlineglass.hook.ModernHookEntry' in z.read('META-INF/xposed/java_init.list')
        scope=z.read('META-INF/xposed/scope.list').splitlines()
        for pkg in (b'com.whatsapp', b'com.instagram.android', b'com.sec.android.gallery3d', b'com.samsung.android.dialer', b'com.sec.android.app.clockpackage'):
            assert pkg in scope, pkg
        assert len(scope)==len(set(scope))
        assert all('lib/'+abi+'/libtabs_menu_sdf.so' in z.namelist()
                   for abi in ('armeabi-v7a','arm64-v8a','x86','x86_64'))
        assert b'nativePressGlow(target, p)' in z.read('assets/press.agsl')
        assert b'float light=0.5+0.5*dot(normal' in z.read('classes4.dex')
    with tempfile.TemporaryDirectory() as work:
        d=Path(work)/'decoded'
        subprocess.run(['java','-Xmx3g','-jar',root/'herramientas/apktool_2.10.0.jar',
                        'd','-r','-o',d,apk], check=True)
        audit_classes(d)
        from samsung_apps import APPS, BASE
        adapters=d/'smali'/BASE
        registry=(adapters/'TargetAdapterRegistry.smali').read_text()
        specs=(d/'smali/o83.smali').read_text()
        native=(d/'smali_classes4/tabs/NativeTabs.smali').read_text()
        for key,name,pkg,suffix,labels in APPS:
            assert f'/{key}/NativeAdapter;->INSTANCE' in registry
            assert f'/{key}/TargetSpecKt;->getTargetSpec' in specs
            spec=(adapters/key/'TargetSpecKt.smali').read_text()
            assert pkg in spec and all('"'+label+'"' in spec for label in labels)
            assert pkg+suffix in native and pkg+suffix in (adapters/key/'HookSignalsKt.smali').read_text()
            assert '->findSamsung(' in (adapters/key/'NativeAdapter.smali').read_text()
        assert '->selectedSamsung(' in (adapters.parent/'GlassHostLayout.smali').read_text()
        wa=d/'smali_classes3'
        home=(wa/'LtWaHome.smali').read_text()
        assert '->setApplicationLocales(' not in (adapters.parent/'TargetAppLanguageSync.smali').read_text()
        assert '->scaledDensity:F' not in (wa/'LtWaText.smali').read_text()
        zone=(wa/'LtWaOnce$Zone.smali').read_text()
        assert '->postDelayed(' not in zone and zone.count('->fire()V')==1
        assert '->stamp(' in (adapters.parent/'GlassHostLayout.smali').read_text()
        check_startup(adapters.parent)
        check_direct_chat(adapters.parent,wa)
        check_preview(home)
        assert 'LLtWaHome;->flow(' not in home and 'LLtWaHome;->two(' in home
        mic=(wa/'LtWaTalk.smali').read_text().split('.method private record(')[1].split('.end method')[0]
        assert 'send_container' in mic and '->fill:I' in mic
        assert all(x not in mic for x in ('LLtWaDisc;', '->swap(', '->setAlpha('))
        ig=d/'smali/io/github/offlineglass/hook/adapters/instagram'
        adapter=(ig/'InstagramAdapter.smali').read_text().split('.method public pageFeedCollapseEnabled(')[1].split('.end method')[0]
        assert '->G0:Z' in adapter
        page=(ig/'InstagramNavigationState.smali').read_text().split('.method public feedCollapsePage(')[1].split('.end method')[0]
        assert '->getReels()Z' in page and '0x2ee' in page and 'FeedCollapsePage;-><init>' in page
        assert page.count('return-object')==2
    print('3.1.4 package checks passed')

if __name__=='__main__':
    check(Path(sys.argv[1]),Path(sys.argv[2]))
