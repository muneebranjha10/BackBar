"""Static regression checks on the two rebuilt DEX files, using SDK dexdump."""
from merge import require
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
                    if base and current=="Lio/github/offlineglass/hook/adapters/TargetAdapterRegistry;":
                        raw=raw.replace(b'LMusicTabs;.adapters:',b'LDuoGoogle;.adapters:')
                    if base and current=="Lo83;":
                        raw=raw.replace(b'LMusicTabs;.specs:',b'LDuoGoogle;.specs:')
                    if base and current=="Lkb;":
                        raw=raw.replace(b'LMusicTabs;.versions:',b'LDuoGoogle;.versions:')
                    if current is not None:
                        out[current].update(raw)
                require(p.wait()==0,'dexdump failed')
    return {k:v.digest() for k,v in out.items()}

def compare(b,r):
    expect = normalized(b,['classes.dex'],base=True)
    actual = normalized(r,['classes.dex'])
    require(expect.keys()==actual.keys(),'Different class lists')
    diff=[k for k in actual if expect[k]!=actual[k]]
    require(not diff, f'{len(diff)} classes with unexpected changes: {diff[:20]}')
    print('Matched symbolic bytecode for',len(actual),'classes with only the adapter, target and version registrations redirected.')

if __name__=='__main__':
    import sys
    with zipfile.ZipFile(sys.argv[1]) as b, zipfile.ZipFile(sys.argv[2]) as r:
        compare(b,r)
