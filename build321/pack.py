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
            for old,fresh in [(code(244),code(245)),('3.2.0'.encode('utf-16le'),'3.2.1'.encode('utf-16le'))]:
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
