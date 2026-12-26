"""Check the assembled module with the same apktool used by the build.

python3 standalone/verify_310.py LiquidTab-codigo Liquid-Bar-Tabs.apk
"""
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

def check(root, apk):
    with zipfile.ZipFile(apk) as z:
        assert z.testzip() is None
        assert '3.1.0'.encode('utf-16le') in z.read('AndroidManifest.xml')
        assert b'io.github.offlineglass.hook.ModernHookEntry' in z.read('META-INF/xposed/java_init.list')
        scope=z.read('META-INF/xposed/scope.list').splitlines()
        for pkg in (b'com.whatsapp', b'com.instagram.android', b'com.sec.android.gallery3d', b'com.samsung.android.dialer', b'com.sec.android.app.clockpackage'):
            assert pkg in scope, pkg
        assert b'float light=0.5+0.5*dot(normal' in z.read('classes4.dex')
    with tempfile.TemporaryDirectory() as work:
        d=Path(work)/'decoded'
        subprocess.run(['java','-Xmx3g','-jar',root/'herramientas/apktool_2.10.0.jar',
                        'd','-r','-o',d,apk], check=True)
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
    print('3.1.0 package checks passed')

if __name__=='__main__':
    check(Path(sys.argv[1]),Path(sys.argv[2]))
