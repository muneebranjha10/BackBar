"""Static regression checks on the two rebuilt DEX files, using SDK dexdump."""
from merge import REGISTRY, ADAPTER, OLD, OLD_HELPER, WATCHERS, MAIN, require
import argparse, re, subprocess, tempfile, zipfile
from pathlib import Path
import hashlib

def normalized(z, names, base=False):
    # Compare symbolic bytecode and access flags while ignoring file positions and constant pool indices.
    out = {}
    with tempfile.TemporaryDirectory() as d:
        for name in names:
            dex = Path(d)/name
            dex.write_bytes(z.read(name))
            with subprocess.Popen(['dexdump','-d',str(dex)],stdout=subprocess.PIPE) as p:
                current=None
                for raw in p.stdout:
                    if raw.startswith(b'  Class descriptor'):
                        current=raw.split(b"'")[1].decode()
                        require(current not in out, 'Duplicate '+current)
                        out[current]=hashlib.sha256()
                    elif raw.startswith((b'Class #', b'  source_file_idx',b'      positions',b'      locals',b'        0x')) or current is None:
                        continue
                    elif raw[:1]!=b' ' and b'|' in raw:
                        raw=raw.split(b'|',1)[1]
                        if raw.startswith(b'['):
                            raw=raw.split(b'] ',1)[1]
                        else:
                            raw=re.sub(rb' // (method|type|field|string|proto)@[0-9a-f]+$',b'',raw)
                    if base and current==MAIN:
                        raw=raw.replace(b'Ltabs/Publish;.attach:',b'Ltabs/Presets;.attach:')
                    if current is not None:
                        out[current].update(raw)
                require(p.wait()==0,'dexdump failed')
    return {k:v.digest() for k,v in out.items()}

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('base')
    parser.add_argument('donor')
    parser.add_argument('result')
    args=parser.parse_args()
    with zipfile.ZipFile(args.base) as b,zipfile.ZipFile(args.donor) as d,zipfile.ZipFile(args.result) as r:
        changed=['classes.dex','classes5.dex']
        expect=normalized(b,changed,base=True)
        for k in OLD|OLD_HELPER:
            del expect[k]
        other=normalized(d,['classes.dex','classes7.dex'])
        for k in REGISTRY|ADAPTER|WATCHERS:
            expect[k]=other[k]
        actual=normalized(r,changed)
        require(expect.keys()==actual.keys(),'Different class lists')
        diff=[k for k in actual if expect[k]!=actual[k]]
        require(not diff, f'{len(diff)} classes with unexpected changes: {diff[:20]}')
        print('Matched symbolic bytecode for',len(actual),'classes including',len(REGISTRY|ADAPTER|WATCHERS),'donor classes.')
if __name__=='__main__':
    main()
