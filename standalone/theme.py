"""LiquidTab v120 manager theme. Run with the unpacked source directory."""
from pathlib import Path
import hashlib, subprocess, sys, tempfile, zipfile

root=Path(sys.argv[1]).resolve()
base=root/'base/base-sin-classes3.apk'
tool=root/'herramientas/apktool_2.10.0.jar'
assert hashlib.sha256(base.read_bytes()).hexdigest()=='661d5d95fa50c3842a7123fabe66edebf0425e2e4a85cf175a882703b615f70d'
assert hashlib.sha256(tool.read_bytes()).hexdigest()=='c0350abbab5314248dfe2ee0c907def4edd14f6faef1f5d372d3d4abd28f0431'
def run(*args):
    subprocess.run(['java','-Xmx3g','-jar',tool,*args],check=True)

def theme(folder):
    def patch(name,changes):
        file=folder/'smali'/(name+'.smali')
        code=file.read_text()
        for before,after in changes.items():
            assert code.count(before)==1,(name,before,code.count(before))
            code=code.replace(before,after)
        file.write_text(code)
    # LiquidBar dark and light palette, preserving LiquidTab's theme selection.
    patch('j91',{'0xffafc6ffL':'0xffb5c8e8L','0xffc0c6ddL':'0xffb3b5bbL',
                 '0xff2f5fa7L':'0xff0088ffL','0xff52627bL':'0xff59595eL'})
    patch('rs0',{'0xb2ebebf5L':'0xffb3b5bbL','0xff1c1c1eL':'0xff19191dL',
                 '0xfff8f8faL':'0xffffffffL','0x2bffffff':'0x1fffffff',
                 '0xffff4245L':'0xffff453aL','0xffff383cL':'0xffff453aL'})
    patch('bq0',{'0xff30d158L':'0xff729ed2L'})
    patch('ia1',{'0xff30d158L':'0xff729ed2L'})
    for n in ('yo0','z01'):
        patch(n,{'0xff0091ffL':'0xffb5c8e8L'})
    # Keep the version value and all existing destinations.
    patch('vq1',{'const-string v2, "LiquidTab "':r'const-string v2, "Created by s23_hype\nLiquidTab "',
                 'const-string v1, "LiquidTab "':r'const-string v1, "Created by s23_hype\nLiquidTab "'})

with tempfile.TemporaryDirectory() as temp:
    work=Path(temp)
    decoded=work/'decoded'
    run('d','-r','-o',decoded,base)
    theme(decoded)
    run('b',decoded,'-o',work/'menu.apk')
    with zipfile.ZipFile(work/'menu.apk') as menu:
        dex=menu.read('classes.dex')
        assert b'Created by s23_hype' in dex
    with zipfile.ZipFile(base) as original, zipfile.ZipFile(work/'patched.apk','w') as out:
        for entry in original.infolist():
            data=dex if entry.filename=='classes.dex' else original.read(entry)
            out.writestr(entry,data)
    base.write_bytes((work/'patched.apk').read_bytes())

