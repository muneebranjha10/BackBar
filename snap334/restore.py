"""Restore build 258 with the previous signed APK and the zstd patch on this branch."""
from pathlib import Path
import hashlib, tempfile, subprocess, os

BASE='Liquid-Bar-Tabs-3.3.3-build257.apk'
NAME='Liquid-Bar-Tabs-3.3.4-build258.apk'
SHA='802856ed056b69aa39b4ebb8841993ff3615d16fed92b3a14c7632ffaee4d2f9'
def check(path,digest):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=digest:
        raise SystemExit('File hash mismatch: '+str(path))

def main():
    here=Path(__file__).resolve().parent
    base=here.parent/BASE
    dest=here.parent/NAME
    if not dest.exists():
        check(base,'0579d915ecb07ce020a9d0f4bd37d42706eca43b7fc865517dec8d92fd90513b')
        with tempfile.TemporaryDirectory(dir=here.parent) as d:
            patch=Path(d)/'update.zst'
            patch.write_bytes(b''.join((here/'chunks'/f'part-{i:03}').read_bytes() for i in range(5)))
            check(patch,'0deca262d723721fc033988ed62c3de5d96c328a37d4272d9e240ed0c2ddee94')
            result=Path(d)/NAME
            subprocess.run(['zstd','-d','--long=27','--patch-from='+str(base),str(patch),'-o',str(result)],check=True)
            check(result,SHA)
            os.link(result,dest)
    check(dest,SHA)
    print('Verified', dest)
if __name__=='__main__': main()
