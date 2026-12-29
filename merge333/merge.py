"""Rebuild Liquid Bar Tabs 3.3.3 from the two exact test inputs with Android SDK Build Tools."""
import argparse
import hashlib
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import zipfile
import zlib

BASE = '616da9729b65ee518369bc7c7a3422b2b3c7eb32b0446a531f712b39dc4b4f62'
DONOR = '5a71c69d4669959cd54dc29d9c96653aeff1296f6a402fe6393e022b710bfa26'
REGISTRY = {'Lio/github/offlineglass/hook/adapters/TargetAdapterRegistry;', 'Lo83;', 'Lkb;',
            'Lio/github/offlineglass/hook/HookCoordinator;'}
ADAPTER = {'LLtTabsFix;', 'LLtTabsFix$State;', 'LSnapRow;'}
WATCHERS = {'Ltabs/Opts;', 'Ltabs/Opts$1;', 'Ltabs/Opts$2;', 'Ltabs/Presets;',
            'Ltabs/Presets$$ExternalSyntheticLambda0;'} | {
            'Ltabs/Opts$$ExternalSyntheticLambda%d;' % i for i in range(4)}
MAIN = 'Lio/github/offlineglass/MainActivity;'
OLD = {'Lio/github/offlineglass/hook/adapters/snapchat/' + name + ';'
       for name in ('NativeAdapter','TargetSpecKt','HookSignalsKt')}
OLD_HELPER = {'Ltabs/SnapTabs;'}
SIG = re.compile(r'META-INF/[^/]+\.(?:SF|MF|RSA|DSA|EC)', re.I)

def require(condition, message):
    if not condition:
        raise ValueError(message)

def number(data, pos):
    return struct.unpack_from('<I', data, pos)[0]

def classes(data):
    require(data[:8] in [b'dex\n035\0', b'dex\n039\0'], 'Unexpected input DEX format')
    strings, types, count, offset = [number(data, p) for p in (60, 68, 96, 100)]
    for p in range(offset, offset + 32*count, 32):
        string_id = number(data, types + number(data, p)*4)
        start = number(data, strings + string_id*4)
        while data[start] & 128:
            start += 1
        start += 1
        yield data[start:data.index(b'\0',start)].decode('utf-8'), data[p:p+32]

def select(data, names, include=True):
    # Produce a temporary D8 input with only the requested class definitions.
    # D8 rewrites reachable code, IDs and data sections into a new clean DEX.
    table = dict(classes(data))
    require(names <= table.keys(), f'Missing classes: {names-table.keys()}')
    rows = b''.join(v for k,v in table.items() if (k in names)==include)
    selected = len(rows)//32
    result = bytearray(data)
    old_count, offset = struct.unpack_from('<II',data,96)
    result[offset:offset+32*old_count] = rows.ljust(old_count*32, b'\0')
    struct.pack_into('<I',result,96,selected)
    m = number(data,52)
    maps = [p for p in range(m+4,m+4+12*number(data,m),12) if number(data,p)==6]
    require(len(maps)==1 and number(data,maps[0]+8)==offset, 'Invalid class map')
    struct.pack_into('<I',result,maps[0]+4,selected)
    result[12:32] = hashlib.sha1(result[32:]).digest()
    struct.pack_into('<I',result,8,zlib.adler32(result[12:]))
    return bytes(result)

def compile_dex(work, parts):
    work.mkdir()
    args = []
    for i, part in enumerate(parts):
        path = work / f'part{i}.dex'
        path.write_bytes(part)
        args.append(str(path))
    out = work/'output'
    out.mkdir()
    subprocess.run(['d8','--debug','--no-desugaring','--min-api','28','--output',str(out),*args],check=True)
    require(len(list(out.glob('*.dex')))==1, 'Unexpected D8 multidex output')
    return (out/'classes.dex').read_bytes()

def manifest(raw):
    # Both inputs have identical binary XML except the version name.
    before = '3.3.2'.encode('utf-16le')
    after = '3.3.3'.encode('utf-16le')
    old = struct.pack('<HBBI',8,0,16,256)
    new = struct.pack('<HBBI',8,0,16,257)
    require(raw.count(before)==raw.count(old)==1 and raw.index(old)==5852, 'Unexpected manifest')
    return raw.replace(before,after).replace(old,new)

def checked(path, expected):
    require(hashlib.sha256(path.read_bytes()).hexdigest()==expected, f'Wrong input: {path}')
    subprocess.run(['apksigner','verify',str(path)],check=True)
    return zipfile.ZipFile(path)

def inventory(z):
    seen = set()
    for name in z.namelist():
        if re.fullmatch(r'classes\d*\.dex', name):
            blob = z.read(name)
            names = [entry for entry,_ in classes(blob)]
            require(not (set(names) & seen) and len(names)==len(set(names)), f'Duplicate definitions: {name}')
            seen.update(names)
    return seen

def assemble(base, donor, work, dest):
    # Preserve 3.3.2 onCreate and onResume. Presets.attach calls Publish.attach first,
    # then installs one settings listener. Only these two calls reference Publish in
    # the base primary DEX. Secondary DEX and donor references stay unchanged.
    app = base.read('classes.dex')
    before, after = b'Ltabs/Publish;', b'Ltabs/Presets;'
    require(app.count(before)==1 and len(before)==len(after) and after not in app,
            'Unexpected publish references')
    activity = select(app.replace(before,after), {MAIN})
    # 3.2.5 HookCoordinator delegates to Perf.resume through Opts and
    # to LtThreads.resumeDirectChat through LtTabsFix.

    # Registration, spec and version map must be replaced as a unit.
    primary = compile_dex(work/'core', [
        select(app, REGISTRY|OLD|{MAIN}, False), activity,
        select(donor.read('classes.dex'), REGISTRY),
        select(donor.read('classes7.dex'), ADAPTER|WATCHERS)])
    samsung = compile_dex(work/'samsung', [
        select(base.read('classes5.dex'), OLD_HELPER, False)])
    updates = {'classes.dex':primary, 'classes5.dex':samsung,
               'AndroidManifest.xml':manifest(base.read('AndroidManifest.xml'))}
    unaligned = work/'unsigned.apk'
    with zipfile.ZipFile(unaligned,'w') as z:
        for i in base.infolist():
            if SIG.fullmatch(i.filename):
                continue
            data = updates[i.filename] if i.filename in updates else base.read(i.filename)
            item = zipfile.ZipInfo(i.filename,i.date_time)
            item.compress_type = i.compress_type
            item.external_attr = i.external_attr
            z.writestr(item,data)
    subprocess.run(['zipalign','-f','-P','16','4',str(unaligned),str(dest)],check=True)
    verify(base,dest)

def verify(base, dest):
    with zipfile.ZipFile(dest) as z:
        require(z.testzip() is None, 'ZIP CRC failure')
        require(inventory(z)==(inventory(base)-OLD-OLD_HELPER)|ADAPTER|WATCHERS, 'Unexpected code changes')
        required = {n for n in base.namelist() if not SIG.fullmatch(n)}
        require(required=={n for n in z.namelist() if not SIG.fullmatch(n)}, 'Unexpected APK entries')
        for name in required-{'classes.dex','classes5.dex','AndroidManifest.xml'}:
            require(z.read(name)==base.read(name), f'Changed: {name}')
        require(z.read('AndroidManifest.xml')==manifest(base.read('AndroidManifest.xml')), 'Manifest changed')
        require(b'com.snapchat.android' in z.read('META-INF/xposed/scope.list').splitlines(),'Snapchat scope missing')
        print('Checked',len(inventory(z)),'classes and',len(required),'files')
    subprocess.run(['zipalign','-c','-P','16','4',str(dest)],check=True)
    badging=subprocess.check_output(['aapt','dump','badging',str(dest)],text=True)
    require("name='io.github.offlineglass' versionCode='257' versionName='3.3.3'" in badging,'Version mismatch')
    print(badging.splitlines()[0])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('base',type=Path)
    parser.add_argument('donor',type=Path)
    parser.add_argument('output',type=Path)
    parser.add_argument('--verify-signed',action='store_true')
    args=parser.parse_args()
    with checked(args.base,BASE) as base, checked(args.donor,DONOR) as donor:
        if args.verify_signed:
            subprocess.run(['apksigner','verify','--verbose','--print-certs',str(args.output)],check=True)
            verify(base,args.output)
        else:
            require(not args.output.exists(), 'Choose a new output file')
            with tempfile.TemporaryDirectory() as d:
                assemble(base,donor,Path(d),args.output)
            print('Aligned unsigned APK ready to sign:',args.output)

if __name__=='__main__':
    main()
