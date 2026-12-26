"""LiquidTab v120 manager theme. Run with the unpacked source directory."""
from pathlib import Path
import hashlib, subprocess, sys, tempfile, zipfile

root=Path(sys.argv[1]).resolve()
base=root/'base/base-sin-classes3.apk'
tool=root/'herramientas/apktool_2.10.0.jar'
assert hashlib.sha256(base.read_bytes()).hexdigest()=='661d5d95fa50c3842a7123fabe66edebf0425e2e4a85cf175a882703b615f70d'
assert hashlib.sha256(tool.read_bytes()).hexdigest()=='c0350abbab5314248dfe2ee0c907def4edd14f6faef1f5d372d3d4abd28f0431'
def run(*args):
    subprocess.run(['java','-Xmx3g','-jar',tool,*args],check=True)

import os,struct,shutil
src=Path(__file__).resolve().parent
sdk=Path(os.environ['ANDROID_HOME'])
jar=sdk/'platforms/android-35/android.jar'
tools=sdk/'build-tools/35.0.0'
def call(*args):
    subprocess.run(args,check=True)
def rename(data):
    b=bytearray(data)
    pos=12
    typ,header,size,count,styles,flags,start,styleStart=struct.unpack_from('<HH6I',b,pos)
    assert typ==1 and flags==256 and not styles and not styleStart
    found=0
    for i in range(count):
        loc=pos+header+4*i
        offset,=struct.unpack_from('<I',b,loc)
        addr=pos+start+offset
        if b[addr:addr+12]==b'\x09\x09LiquidTab\x00':
            struct.pack_into('<I',b,loc,size-start)
            found+=1
    assert found==1
    name=b'Liquid Bar Tabs'
    raw=bytes([len(name)]*2)+name+b'\0'
    raw+=bytes(-len(raw)%4)
    b[pos+size:pos+size]=raw
    struct.pack_into('<I',b,pos+4,size+len(raw))
    struct.pack_into('<I',b,4,len(b))
    return b
with tempfile.TemporaryDirectory() as temp:
    work=Path(temp)
    decoded=work/'decoded'
    run('d','-r','-o',decoded,base)
    main=decoded/'smali/io/github/offlineglass/MainActivity.smali'
    s=main.read_text()
    i=s.index('    new-instance v0, Lfl1;',s.index('.method public final onCreate('))
    j=s.index('.end method',i)
    main.write_text(s[:i]+'    invoke-static {p0}, Ltabs/Tabs;->show(Landroid/app/Activity;)V\n    return-void\n'+s[j:])
    run('b',decoded,'-o',work/'menu.apk')
    with zipfile.ZipFile(work/'menu.apk') as menu:
        dex=menu.read('classes.dex')
        assert b'Ltabs/Tabs;' in dex
    classes=work/'classes'
    classes.mkdir()
    call('javac','-encoding','UTF-8','-source','8','-target','8','-cp',jar,'-d',classes,src/'Tabs.java')
    call(tools/'d8','--min-api','35','--lib',jar,'--output',work/'ui.zip',*classes.rglob('*.class'))
    with zipfile.ZipFile(work/'ui.zip') as ui: uiDex=ui.read('classes.dex')
    res=work/'res/drawable'
    res.mkdir(parents=True)
    shutil.copy(src/'icon.xml',res/'tabs.xml')
    (work/'AndroidManifest.xml').write_text('<manifest package="tabs.icon" />')
    call(tools/'aapt2','compile','--dir',work/'res','-o',work/'icon.zip')
    call(tools/'aapt2','link','-I',jar,'--manifest',work/'AndroidManifest.xml','--min-sdk-version','35','-o',work/'icon.apk',work/'icon.zip')
    with zipfile.ZipFile(work/'icon.apk') as z: icon=z.read('res/drawable/tabs.xml')
    with zipfile.ZipFile(base) as original, zipfile.ZipFile(work/'patched.apk','w') as out:
        for entry in original.infolist():
            data=original.read(entry)
            if entry.filename=='classes.dex':data=dex
            elif entry.filename=='resources.arsc':data=rename(data)
            elif entry.filename=='res/eo.xml':data=icon
            elif entry.filename in ['res/E4.xml','res/av.xml']:
                assert data.count(struct.pack('<I',0x7f050014))==1
                data=data.replace(struct.pack('<I',0x7f050014),struct.pack('<I',0x7f050015))
            out.writestr(entry,data)
        out.writestr('classes4.dex',uiDex,compress_type=zipfile.ZIP_DEFLATED)
        out.write(src/'freddy.webp','assets/freddy.webp',compress_type=zipfile.ZIP_STORED)
    base.write_bytes((work/'patched.apk').read_bytes())
