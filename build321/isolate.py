"""Namespace AndroidX definitions that R8 kept under their original names.
Verify JNI entry classes against the existing module before reusing them."""
from pathlib import Path
import re
def index(base):
    return {f.relative_to(root).as_posix()[:-6]:f for root in Path(base).glob('smali*') if root.is_dir() for f in root.rglob('*.smali')}
base=index('decoded')
dock=index('component')
dupes=sorted(base.keys()&dock.keys())
rename={}
shared={}
for name in dupes:
    src=dock[name].read_text()
    if ' native ' in src or name.endswith('/LiquidMenuNativeField'):
        shared[name]=base[name].read_text()
        continue
    assert name.startswith(('androidx/','android/support/')),name
    rename[name]='tabs/isolated324/'+name
print('Component namespaced',len(rename),'shared JNI bridges',list(shared))
changes={}
for old,new in rename.items():
    changes['L'+old+';']='L'+new+';'
    changes['"'+old.replace('/','.')+'"']='"'+new.replace('/','.')+'"'
pattern=re.compile('|'.join(map(re.escape,changes))) if changes else None
for name,f in dock.items():
    if name in shared:
        f.unlink()
        continue
    src=f.read_text()
    if not any(x in src for x in ('Landroidx/','Landroid/support/','"androidx.','"android.support.','Lio/github/neoruaa/glasmio/')):continue
    for target,impl in shared.items():
        key='L'+target+';->'
        if key not in src:continue
        for member in re.findall(re.escape(key)+r'([^\s,]+)',src):
            assert member in impl,(target,member,'incompatible native bridge')
    if pattern:
        edited=pattern.sub(lambda m:changes[m[0]],src)
        if src!=edited:f.write_text(edited)
print('Verified component JNI references')
