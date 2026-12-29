"""Build the settings-only update on top of the pinned 3.4.0 Music code."""
import argparse, hashlib, struct, subprocess, sys, tempfile, zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent/'music340'))
from build import BASE, BEFORE, AFTER, DEX, MANIFEST, compile_music, run
from merge import SIG, checked, classes, compile_dex, inventory, require, select
from test_code import normalized

SETTINGS = 'classes7.dex'
TUNING = 'Ltabs/Tuning;'

def version(raw):
    before, after = [x.encode('utf-16le') for x in ('3.3.6', '3.4.1')]
    a, b = [struct.pack('<HBBI',8,0,16,x) for x in (260,265)]
    require(raw.count(before)==raw.count(a)==1 and raw.index(a)==5852, 'Unknown manifest')
    return raw.replace(before,after).replace(a,b)

def settings(data, work, jar):
    obj, out = work/'profiles', work/'settings'
    obj.mkdir()
    out.mkdir()
    run('javac','--release','8','-Xlint:-options','-d',obj,HERE/'Tuning.java',
        HERE/'tests'/'Perf.java',HERE/'tests'/'ProfileTest.java')
    run('java','-cp',obj,'tabs.ProfileTest')
    run('d8','--lib',jar,'--debug','--no-desugaring','--min-api','28',
        '--output',out,obj/'tabs'/'Tuning.class')
    patch = (out/'classes.dex').read_bytes()
    require(set(dict(classes(patch)))=={TUNING}, 'Unexpected classes in settings patch')
    return compile_dex(work/'merged',[select(data,{TUNING},False),patch])

def assemble(base, dest, work, jar):
    changes = {MANIFEST: version(base.read(MANIFEST)),
               SETTINGS: settings(base.read(SETTINGS),work,jar),
               DEX: compile_music(work,jar)}
    raw = work/'raw.apk'
    with zipfile.ZipFile(raw,'w') as z:
        for info in base.infolist():
            name = info.filename
            if SIG.fullmatch(name): continue
            item = zipfile.ZipInfo(name,info.date_time)
            item.compress_type, item.external_attr = info.compress_type, info.external_attr
            z.writestr(item,changes[name] if name in changes else base.read(name))
    run('zipalign','-P','16','4',raw,dest)

def verify(base, dest):
    run('zipalign','-c','-P','16','4',dest)
    with zipfile.ZipFile(dest) as apk:
        require(apk.testzip() is None and len(apk.namelist())==len(set(apk.namelist())), 'Invalid ZIP')
        names = lambda z: {n for n in z.namelist() if not SIG.fullmatch(n)}
        require(names(base)==names(apk), 'APK entries changed')
        require(inventory(apk)==(inventory(base)-BEFORE)|AFTER, 'Unexpected classes')
        require(apk.read(MANIFEST)==version(base.read(MANIFEST)), 'Unexpected manifest')
        for n in names(base)-{DEX,SETTINGS,MANIFEST}:
            require(apk.read(n)==base.read(n), 'Unexpected change '+n)
        # Match the actual shipped Music and rendering code in 3.4.0 build 264.
        for n, digest in [(DEX,'9b1d894b5d764381a29987d0579916d6a9e3ce9b8540310e94cbd0631e9da95e'),
                          ('classes3.dex','21861ccccd4fd8c53de555162ed58f0e4d24ffb4fd006b995cf6070de6e8c242')]:
            require(hashlib.sha256(apk.read(n)).hexdigest()==digest, 'Mismatch with 3.4.0 in '+n)
        old, new = normalized(base,[SETTINGS]), normalized(apk,[SETTINGS])
        changed = {k for k in old if old[k]!=new.get(k)}
        require(old.keys()==new.keys() and changed=={TUNING}, f'Unexpected settings changes {changed}')
        for label in [b'Midrange',b'Low-end',b'High-end',b'Preset',b'Auto battery saver']:
            require(label in apk.read(SETTINGS), 'Missing '+str(label))
        print('Matched all settings classes except Tuning and verified the 3.4.0 renderer and Music hashes.')
    line = subprocess.check_output(['aapt','dump','badging',str(dest)],text=True).splitlines()[0]
    require("name='io.github.offlineglass' versionCode='265' versionName='3.4.1'" in line,'Bad version')
    print(line)

if __name__=='__main__':
    p = argparse.ArgumentParser()
    p.add_argument('base',type=Path)
    p.add_argument('output',type=Path)
    p.add_argument('--verify-signed',action='store_true')
    p.add_argument('--jar',type=Path)
    args = p.parse_args()
    with checked(args.base,BASE) as base:
        if args.verify_signed:
            run('apksigner','verify','--print-certs',args.output)
        else:
            with tempfile.TemporaryDirectory() as work:
                assemble(base,args.output,Path(work),args.jar)
        verify(base,args.output)
