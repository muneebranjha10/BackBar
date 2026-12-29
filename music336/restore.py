"""Restore build 260 with the previous signed APK and the zstd patch on this branch."""
from pathlib import Path
import hashlib, tempfile, subprocess, os

BASE='Liquid-Bar-Tabs-3.3.4-build258.apk'
NAME='Liquid-Bar-Tabs-3.3.6-build260.apk'
SHA='8dbaf481c1fe5dc8252ed03458e2516db2b1cd6cb2af074c23ce9f4ee4263853'
def check(path,digest):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=digest:
        raise SystemExit('File hash mismatch: '+str(path))

def main():
    here=Path(__file__).resolve().parent
    base=here.parent/BASE
    dest=here.parent/NAME
    if not dest.exists():
        check(base,'802856ed056b69aa39b4ebb8841993ff3615d16fed92b3a14c7632ffaee4d2f9')
        with tempfile.TemporaryDirectory(dir=here.parent) as d:
            patch=Path(d)/'update.zst'
            patch.write_bytes(b''.join((here/'chunks'/f'part-{i:03}').read_bytes() for i in range(4)))
            check(patch,'c65f8ad16bace6090ea9d2d1a4353c3c38ad70e1528cb9a32edff588f62b50eb')
            result=Path(d)/NAME
            subprocess.run(['zstd','-d','--long=27','--patch-from='+str(base),str(patch),'-o',str(result)],check=True)
            check(result,SHA)
            os.link(result,dest)
    check(dest,SHA)
    print('Verified', dest)
if __name__=='__main__': main()
