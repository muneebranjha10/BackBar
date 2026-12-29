import zipfile, struct, re, copy
from pathlib import Path
def code(n):return struct.pack('<HBBI',8,0,16,n)
with zipfile.ZipFile('Liquid-Bar-Tabs-3.2.0.apk') as base, zipfile.ZipFile('rebuilt.apk') as new, zipfile.ZipFile('unsigned.apk','w') as out:
    dex=1+len([n for n in base.namelist() if re.fullmatch('classes[0-9]*.dex',n)])
    for f in base.infolist():
        name=f.filename
        if re.fullmatch('META-INF/[^/]+\\.(SF|RSA|DSA|EC|MF)',name,re.I):continue
        data=(new if name=='classes.dex' else base).read(name)
        if name=='AndroidManifest.xml':
            for old,fresh in [(code(244),code(248)),('3.2.0'.encode('utf-16le'),'3.2.4'.encode('utf-16le'))]:
                assert data.count(old)==1
                data=data.replace(old,fresh)
        info=copy.copy(f)
        info.extra=b''
        out.writestr(info,data)
    extra=f'classes{dex}.dex'
    assert extra not in base.namelist()
    out.write('dex/classes.dex',extra)
    out.write('build321/Glasmio-LICENSE.txt','META-INF/Glasmio-0.1.7-LICENSE.txt')
    print('Samsung motion library',extra)
    # Verify that a single class loader can resolve all bridge references.
    def classes(b):
        def u(i):return struct.unpack_from('<I',b,i)[0]
        names=set()
        for i in range(u(96)):
            index=u(u(100)+32*i)
            pos=u(u(60)+4*u(u(68)+4*index))
            while b[pos]&128:pos+=1
            names.add(b[pos+1:b.index(b'\0',pos+1)])
        return names
    def dexes(z):return [n for n in z.namelist() if re.fullmatch('classes[0-9]*.dex',n)]
    used=classes(Path('dex/classes.dex').read_bytes())
    for name in dexes(base):used.update(classes((new if name=='classes.dex' else base).read(name)))
    dock=next(Path('dock/build/outputs/apk/release').glob('*.apk'))
    present=set()
    with zipfile.ZipFile(dock) as lib:
        for i,n in enumerate(dexes(lib),dex+1):
            b=lib.read(n)
            names=classes(b)
            overlap=used & names
            assert not overlap,(len(overlap),sorted(overlap)[:30])
            present.update(names);used.update(names)
            out.writestr('classes%d.dex'%i,b)
        assert b'Ltabs/samsung324/Dock;' in present
        for n in lib.namelist():
            if n in out.namelist():continue
            if (n.startswith('lib/') and n.endswith('/libglasmio_liquid_menu_sdf.so')) or n.startswith(('META-INF/glasmio/','assets/glasmio/')):
                out.writestr(n,lib.read(n))
    print('Glasmio component merged, unique classes',len(present))
