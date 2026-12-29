"""Build the unsigned and aligned YouTube Music update from the signed 3.3.4 test APK."""
import argparse, os, struct, subprocess, tempfile, zipfile
from pathlib import Path
from merge import checked, classes, compile_dex, inventory, require, select, SIG
from test_code import compare

HERE = Path(__file__).resolve().parent
BASE = '802856ed056b69aa39b4ebb8841993ff3615d16fed92b3a14c7632ffaee4d2f9'
REGISTRY = {'Lio/github/offlineglass/hook/adapters/TargetAdapterRegistry;'}
EXTRA={'LMusicTabs;', 'LMusicTabs$Glass;', 'LMusicGeometry;'}
SCOPES={'META-INF/xposed/scope.list','assets/xposed_scope'}
PACKAGE=b'com.google.android.apps.youtube.music'
def scope(data):
    require(PACKAGE not in data.splitlines() and data.endswith(b'\n'),'Unexpected scope')
    return data+PACKAGE+b'\n'
def command(*args):
    subprocess.run(list(map(str,args)),check=True)

def manifest(raw):
    before, after = [v.encode('utf-16le') for v in ('3.3.4','3.3.6')]
    old, new = [struct.pack('<HBBI',8,0,16,v) for v in (258,260)]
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
    targets={'Lo83;', 'Lkb;'}
    entry=b'LMusicTabs;'
    prior=b'LSnapGlass;'
    legacy=b'LLtTabsFix;'
    require(data.count(prior)==data.count(legacy)==1 and len(prior)==len(entry)==len(legacy)
            and entry not in data,'Wrong registration classes')
    # Every registration still calls its previous handler first. No per-app hook edits.
    return compile_dex(work/'primary',[select(data,REGISTRY|targets,False),
                       select(data.replace(prior,entry),REGISTRY),
                       select(data.replace(legacy,entry),targets)])

def assemble(base, dest, work, jar):
    extra = compile_patch(work, jar)
    changes = {'classes.dex':primary(base.read('classes.dex'),work),
               'AndroidManifest.xml':manifest(base.read('AndroidManifest.xml'))}
    changes.update({k:scope(base.read(k)) for k in SCOPES})
    raw = work/'raw.apk'
    with zipfile.ZipFile(raw,'w') as z:
        for info in base.infolist():
            name=info.filename
            if SIG.fullmatch(name): continue
            item = zipfile.ZipInfo(name,info.date_time)
            item.compress_type, item.external_attr = info.compress_type, info.external_attr
            z.writestr(item,changes[name] if name in changes else base.read(name))
        item=zipfile.ZipInfo('classes9.dex',base.getinfo('classes.dex').date_time)
        item.compress_type=zipfile.ZIP_STORED
        z.writestr(item,extra)
    command('zipalign','-P','16','4',raw,dest)

def verify(base, dest):
    command('zipalign','-c','-P','16','4',dest)
    with zipfile.ZipFile(dest) as z:
        require(z.testzip() is None, 'Damaged ZIP')
        require(len(z.namelist())==len(set(z.namelist())), 'Repeated entries')
        names={n for n in base.namelist() if not SIG.fullmatch(n)}
        require(names|{'classes9.dex'}=={n for n in z.namelist() if not SIG.fullmatch(n)},'APK entries changed')
        require(inventory(z)==inventory(base)|EXTRA,'Class inventory changed')
        require(set(dict(classes(z.read('classes9.dex'))))==EXTRA, 'Unexpected DEX contents')
        require(z.read('AndroidManifest.xml')==manifest(base.read('AndroidManifest.xml')),'Bad manifest')
        for n in SCOPES: require(z.read(n)==scope(base.read(n)),'Unexpected scope change')
        for n in names-SCOPES-{'classes.dex','AndroidManifest.xml'}:
            require(z.read(n)==base.read(n),'Unexpected entry change '+n)
        require(b'com.snapchat.android' in z.read('META-INF/xposed/scope.list').splitlines(),'Missing scope')
        print('Verified',len(names)-4,'unchanged entries and',len(inventory(z)),'unique classes')
        compare(base,z)
    info=subprocess.check_output(['aapt','dump','badging',str(dest)],text=True)
    require("name='io.github.offlineglass' versionCode='260' versionName='3.3.6'" in info,'Wrong package')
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
