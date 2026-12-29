"""Reassemble the exact signed APK packed for this branch. Python 3, no downloads."""
import hashlib
import lzma
import os
from pathlib import Path
import tempfile

NAME = 'Liquid-Bar-Tabs-3.3.3-build257.apk'
DIGEST = '0579d915ecb07ce020a9d0f4bd37d42706eca43b7fc865517dec8d92fd90513b'
SIZE = 46088776

def main():
    directory = Path(__file__).resolve().parent
    dest = directory.parent / NAME
    if dest.exists():
        if hashlib.sha256(dest.read_bytes()).hexdigest() != DIGEST:
            raise SystemExit('Existing output differs. Move it before restoring.')
        print('Already verified',dest)
        return
    packed = b''.join((directory/'chunks'/f'part-{i:03d}').read_bytes() for i in range(19))
    decoder = lzma.LZMADecompressor(format=lzma.FORMAT_XZ,memlimit=64*1024*1024)
    data = decoder.decompress(packed,max_length=SIZE+1)
    if not decoder.eof or decoder.unused_data or len(data)!=SIZE or hashlib.sha256(data).hexdigest()!=DIGEST:
        raise SystemExit('APK verification failed')
    with tempfile.NamedTemporaryFile(dir=dest.parent,delete=False) as tmp:
        tmp.write(data)
    path=Path(tmp.name)
    try:
        os.link(path,dest)
    finally:
        path.unlink(missing_ok=True)
    print('Restored and verified',dest)

if __name__=='__main__':
    main()
