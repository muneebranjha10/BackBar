"""Replace only the Music DEX and version information in the pinned APK."""
import argparse,os,re,struct,subprocess,tempfile,zipfile,sys
from pathlib import Path
from abi import stubs,resolve_types
HERE=Path(__file__).resolve().parent
sys.path.append(str(HERE.parent/'music336'))
from merge import require,checked,inventory,classes,SIG
BASE='8dbaf481c1fe5dc8252ed03458e2516db2b1cd6cb2af074c23ce9f4ee4263853'
DEX='classes9.dex'
MANIFEST='AndroidManifest.xml'
BEFORE={'LMusicGeometry;','LMusicTabs;','LMusicTabs$Glass;'}
AFTER={'LMusicGeometry;','LMusicTabs;','LMusicTabs$State;','LMusicTabs$Label;'}
def run(*args):
    subprocess.run(list(map(str,args)),check=True)
def version(raw):
    before,after=[x.encode('utf-16le') for x in ('3.3.6','3.3.9')]
    a,b=[struct.pack('<HBBI',8,0,16,x) for x in (260,263)]
    require(raw.count(before)==raw.count(a)==1 and raw.index(a)==5852,'Unknown manifest')
    return raw.replace(before,after).replace(a,b)
def compile_music(work,jar):
    stub,abi,obj,out,tests=[work/n for n in ('stub','abi','obj','out','tests')]
    for folder in (stub,abi,obj,out,tests):folder.mkdir()
    stubs(stub)
    def compile(dest,cp,*files):
        run('javac','--release','8','-Xlint:-options','-cp',cp,'-d',dest,*sorted(files))
    compile(abi,jar,*stub.glob('*.java'))
    cp=os.pathsep.join(map(str,[abi,jar]))
    compile(obj,cp,HERE/'MusicTabs.java',HERE/'MusicGeometry.java')
    compile(tests,obj,HERE/'MusicTest.java')
    run('java','-cp',os.pathsep.join(map(str,[obj,tests])),'MusicTest')
    for path in obj.glob('*.class'):resolve_types(path)
    run('d8','--lib',jar,'--debug','--min-api','28','--no-desugaring','--output',out,*sorted(obj.glob('*.class')))
    return (out/'classes.dex').read_bytes()
def assemble(base,dest,work,jar):
    patch=compile_music(work,jar)
    raw=work/'raw.apk'
    with zipfile.ZipFile(raw,'w') as z:
        for info in base.infolist():
            n=info.filename
            if SIG.fullmatch(n):continue
            data=base.read(n)
            if n==DEX:data=patch
            if n==MANIFEST:data=version(data)
            item=zipfile.ZipInfo(n,info.date_time)
            item.compress_type,item.external_attr=info.compress_type,info.external_attr
            z.writestr(item,data)
    run('zipalign','-P','16','4',raw,dest)
def verify(base,dest):
    run('zipalign','-c','-P','16','4',dest)
    with zipfile.ZipFile(dest) as apk:
        require(apk.testzip() is None and len(apk.namelist())==len(set(apk.namelist())),'Invalid ZIP')
        names=lambda z:{n for n in z.namelist() if not SIG.fullmatch(n)}
        require(names(base)==names(apk),'APK entries changed')
        require(set(dict(classes(base.read(DEX))))==BEFORE and set(dict(classes(apk.read(DEX))))==AFTER,'Unexpected Music code')
        require(inventory(apk)==(inventory(base)-BEFORE)|AFTER,'Unexpected class changes')
        require(apk.read(MANIFEST)==version(base.read(MANIFEST)),'Unexpected manifest')
        for n in names(base)-{DEX,MANIFEST}:
            require(apk.read(n)==base.read(n),'Unexpected change '+n)
        for n in ('META-INF/xposed/scope.list','assets/xposed_scope'):
            require(b'com.google.android.apps.youtube.music' in apk.read(n).splitlines(),'Missing Music scope')
        print('Verified',len(names(base))-2,'unchanged entries including the eight original DEX files and both scopes')
    line=subprocess.check_output(['aapt','dump','badging',str(dest)],text=True).splitlines()[0]
    require("name='io.github.offlineglass' versionCode='263' versionName='3.3.9'" in line,'Bad version')
    print(line)
if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('base',type=Path);p.add_argument('output',type=Path)
    p.add_argument('--verify-signed',action='store_true');p.add_argument('--jar',type=Path)
    a=p.parse_args()
    with checked(a.base,BASE) as z:
        if a.verify_signed:run('apksigner','verify','--print-certs',a.output)
        else:
            with tempfile.TemporaryDirectory() as d:assemble(z,a.output,Path(d),a.jar)
        verify(z,a.output)
