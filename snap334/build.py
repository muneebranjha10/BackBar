"""Build the unsigned and aligned Snapchat update from the signed 3.3.3 test APK."""
import argparse, os, struct, subprocess, tempfile, zipfile
from pathlib import Path
from merge import checked, classes, compile_dex, inventory, require, select, SIG
from test_code import compare

HERE = Path(__file__).resolve().parent
BASE = '0579d915ecb07ce020a9d0f4bd37d42706eca43b7fc865517dec8d92fd90513b'
REGISTRY = {'Lio/github/offlineglass/hook/adapters/TargetAdapterRegistry;'}
EXTRA = {'LSlotMetrics;', 'LSnapGlass;', 'LSnapGlass$State;', 'LSnapChrome;', 'LSnapChrome$Entry;', 'LSnapArtwork;'}

def command(*args):
    subprocess.run(list(map(str,args)),check=True)

def manifest(raw):
    before, after = [v.encode('utf-16le') for v in ('3.3.3','3.3.4')]
    old, new = [struct.pack('<HBBI',8,0,16,v) for v in (257,258)]
    require(raw.count(before)==raw.count(old)==1 and raw.index(old)==5852, 'Unexpected manifest')
    return raw.replace(before,after).replace(old,new)

def compile_patch(work, jar):
    require(jar.is_file(),'Missing Android platform JAR')
    abi, obj, out, tests = [work/name for name in ('abi','obj','out','tests')]
    for d in (abi,obj,out,tests): d.mkdir()
    def javac(dest,cp,*files):
        command('javac','--release','8','-Xlint:-options','-cp',cp,'-d',dest,*sorted(files))
    javac(abi,jar,*(HERE/'stubs').glob('*.java'))
    javac(obj,os.pathsep.join(map(str,[abi,jar])),*(HERE/'src').glob('*.java'))
    javac(tests,obj,HERE/'tests'/'SlotTest.java')
    command('java','-cp',os.pathsep.join(map(str,[obj,tests])),'SlotTest')
    command('d8','--lib',jar,'--min-api','28','--debug','--no-desugaring','--output',out,*sorted(obj.glob('*.class')))
    patch=(out/'classes.dex').read_bytes()
    require(set(dict(classes(patch)))==EXTRA, 'Unexpected patch classes')
    return patch

def primary(data,work):
    old,new = b'LLtTabsFix;',b'LSnapGlass;'
    require(data.count(old)==1 and len(old)==len(new) and new not in data,'Wrong registration class')
    # Limit the new adapter reference to the registry. Keep the legacy controller and hooks.
    return compile_dex(work/'primary',[select(data,REGISTRY,False),select(data.replace(old,new),REGISTRY)])

def assemble(base, dest, work, jar):
    extra = compile_patch(work, jar)
    changes = {'classes.dex':primary(base.read('classes.dex'),work),
               'AndroidManifest.xml':manifest(base.read('AndroidManifest.xml'))}
    raw = work/'raw.apk'
    with zipfile.ZipFile(raw,'w') as z:
        for info in base.infolist():
            name=info.filename
            if SIG.fullmatch(name): continue
            item = zipfile.ZipInfo(name,info.date_time)
            item.compress_type, item.external_attr = info.compress_type, info.external_attr
            z.writestr(item,changes[name] if name in changes else base.read(name))
        item=zipfile.ZipInfo('classes8.dex',base.getinfo('classes.dex').date_time)
        item.compress_type=zipfile.ZIP_STORED
        z.writestr(item,extra)
    command('zipalign','-P','16','4',raw,dest)

def verify(base, dest):
    command('zipalign','-c','-P','16','4',dest)
    with zipfile.ZipFile(dest) as z:
        require(z.testzip() is None, 'Damaged ZIP')
        require(len(z.namelist())==len(set(z.namelist())), 'Repeated entries')
        names={n for n in base.namelist() if not SIG.fullmatch(n)}
        require(names|{'classes8.dex'}=={n for n in z.namelist() if not SIG.fullmatch(n)},'APK entries changed')
        require(inventory(z)==inventory(base)|EXTRA,'Class inventory changed')
        require(set(dict(classes(z.read('classes8.dex'))))==EXTRA, 'Unexpected DEX contents')
        require(z.read('AndroidManifest.xml')==manifest(base.read('AndroidManifest.xml')),'Bad manifest')
        for n in names-{'classes.dex','AndroidManifest.xml'}:
            require(z.read(n)==base.read(n),'Unexpected entry change '+n)
        require(b'com.snapchat.android' in z.read('META-INF/xposed/scope.list').splitlines(),'Missing scope')
        print('Verified',len(names)-2,'unchanged entries and',len(inventory(z)),'unique classes')
        compare(base,z)
    info=subprocess.check_output(['aapt','dump','badging',str(dest)],text=True)
    require("name='io.github.offlineglass' versionCode='258' versionName='3.3.4'" in info,'Wrong package')
    print(info.splitlines()[0])

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('base',type=Path)
    p.add_argument('output',type=Path)
    p.add_argument('--jar',type=Path,default=Path(os.getenv('ANDROID_HOME',''))/'platforms/android-37.0/android.jar')
    p.add_argument('--verify-signed',action='store_true')
    args=p.parse_args()
    with checked(args.base,BASE) as base:
        if args.verify_signed:
            command('apksigner','verify','--verbose','--print-certs',args.output)
        else:
            require(not args.output.exists(),'Choose a new output')
            with tempfile.TemporaryDirectory() as d:
                assemble(base,args.output,Path(d),args.jar)
        verify(base,args.output)
if __name__=='__main__': main()
