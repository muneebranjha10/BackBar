from pathlib import Path
import re,json
folder=Path(__file__).resolve().parent/'glass'
def shaders(folder):
    constants={}
    for file in folder.rglob('*.kt'):
        for m in re.finditer(r'const val (\w+)\s*=\s*((?:"""[\s\S]*?"""|\w+)(?:\s*\+\s*(?:"""[\s\S]*?"""|\w+))*)',file.read_text()):
            constants[m[1]]=re.findall(r'"""[\s\S]*?"""|\w+',m[2])
    def expand(k):
        return ''.join(x[3:-3] if x.startswith('"""') else expand(x) for x in constants[k])
    for k in constants:
        try: yield k,expand(k)
        except (KeyError,RecursionError):pass
import subprocess,hashlib,zipfile,os
def sources(work):
    archive=folder.parent/'glasmio.zip'
    assert hashlib.sha256(archive.read_bytes()).hexdigest()=='fea636be006b7886fd576e2c92327c9ebb7fb4625ac296c3a293ce8c82c4b9bc'
    dest=work/'glasmio'
    with zipfile.ZipFile(archive) as z:z.extractall(dest)
    return dest

def link(decoded,dest,work):
    blocks=dict(shaders(dest))
    effect=blocks['NativePressGlowFunctions']+blocks['PressEffectMain']
    (work/'press.agsl').write_text(effect)
    # Connect source constants only at matching Kotlin/R8 sites. Never patch adapters.
    index={value:name for name,value in blocks.items() if len(value)>250 and 'half4 main' in value}
    sites=[]
    for file in decoded.glob('smali*/*.smali'):
        text=file.read_text()
        if 'half4 main' not in text:continue
        def sub(m):
            literal=m[2].replace("\\'","'").encode().decode('unicode_escape')
            name=index.get(literal)
            if not name:return m[0]
            sites.append((file.stem,name))
            return m[1]+json.dumps(blocks[name])
        updated=re.sub(r'(?m)^( *const-string(?:/jumbo)? \w+, )"(.*half4 main.*)"$',sub,text)
        if updated!=text:file.write_text(updated)
    print('Glasmio 0.1.7 shader links:',sites)
    assert len(sites)>=26 and all(n in dict(sites).values() or any(v==n for _,v in sites) for n in ['GlassRefractionShader','NavigationContainerRefractionShader','NavigationMaterialBlenderShader'])
    bridge=next(decoded.glob('smali*/io/github/neoruaa/glasmio/glass/LiquidMenuNativeField.smali'))
    name='    const-string v0, "glasmio_liquid_menu_sdf"'
    t=bridge.read_text()
    assert t.count(name)==1
    bridge.write_text(t.replace(name,name+'''
    invoke-static {v0}, Ltabs/ManagerLibrary;->select(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0'''))
    (work/'ManagerLibrary.java').write_text("""package tabs;
public final class ManagerLibrary {
 public static String select(String stock){
    return "io.github.offlineglass".equals(android.app.Application.getProcessName()) ? "tabs_menu_sdf" : stock;
 }
}""")

def motion(dest,work):
    # Modified for View interop. Keep the original solver, strip Compose annotations
    # and Kotlin-generated data-class helpers to avoid a second Kotlin runtime.
    src=(dest/'LiquidMenuMorphMotion.kt').read_text()
    core=src[src.index('data class LiquidMenuSpringSpec'):src.index('private fun Rect.isFinite')]
    core=re.sub(r' *@androidx.annotation.RestrictTo.*','',core).replace('data class','class').replace(': Float = 0.2f',': Float').replace(': Float = 3f',': Float')
    spec=(dest/'InteractiveHighlight.kt').read_text()
    out='package tabs\nimport kotlin.math.*\n'+core
    for name,channel,target in [('glowIn','glowProgressAnimation','1'),('glowOut','glowProgressAnimation','0'),('spread','dissipationAnimation','1')]:
        start=spec.index(channel+'.animateTo('+target+'f, spring(')
        ratio,k,eps=spec[start:].split('spring(',1)[1].split(')',1)[0].split(', ')
        out+=f'fun {name}() = LiquidMenuSpringSpec({ratio}, (2.0*PI/sqrt({k})).toFloat())\n'
    (work/'SourceMotion.kt').write_text(out+alert())
def compile_manager(dest,work,classes,sdk):
    motion(dest,work)
    subprocess.run(['kotlinc',work/'SourceMotion.kt','-language-version','2.0','-jvm-target','1.8','-Xno-param-assertions','-Xno-call-assertions','-Xno-receiver-assertions','-d',classes],check=True)
    for cl in classes.rglob('*.class'):
        assert b'kotlin/jvm/internal/Intrinsics' not in cl.read_bytes(),cl
    tools=sorted((sdk/'ndk').glob('*/toolchains/llvm/prebuilt/linux-x86_64/bin'))[-1]
    for abi,target in [('arm64-v8a','aarch64'),('armeabi-v7a','armv7a'),('x86','i686'),('x86_64','x86_64')]:
        out=work/'lib'/abi/'libtabs_menu_sdf.so'
        out.parent.mkdir(parents=True)
        cc=tools/(target+'-linux-android'+('eabi' if abi=='armeabi-v7a' else '')+'26-clang++')
        subprocess.run([cc,'-std=c++17','-shared','-fPIC','-O3','-fno-math-errno','-ffp-contract=off','-fvisibility=hidden','-static-libstdc++','-Wl,-z,max-page-size=16384','-Wl,-soname,libtabs_menu_sdf.so','-s',dest/'liquid_menu_sdf.cpp','-o',out],check=True)
        assert out.read_bytes().count(b'Java_io_github_neoruaa_glasmio_glass_LiquidMenuNativeField_')>=5

def package(out,work,dest):
    for so in work.glob('lib/*/*.so'):out.write(so,so.relative_to(work).as_posix(),compress_type=zipfile.ZIP_STORED)
    for file in ['LICENSE','THIRD_PARTY_NOTICES.md','render/NOTICE.md','render/LICENSE-AndroidLiquidGlass.txt']:
        out.write(dest/file,'assets/licenses/glasmio/'+Path(file).name)
    out.write(work/'press.agsl','assets/press.agsl')

def navigation(decoded):
    """Emit the manager's R8 tab spring table from the upstream Kotlin definitions."""
    import struct
    source=(folder.parent/'NavigationTabMotion.kt').read_text()
    fields={'TrackingCenter':'D','BottomRestingCenter':'E','BottomTrackingWidth':'F','RestingWidth':'G','LensLift':'H'}
    def bits(value):return '0x'+struct.pack('>f',float(value.strip().rstrip('f'))).hex()
    tabs=decoded/'smali_classes2/f52.smali'
    t=tabs.read_text()
    a=t.index('    .locals',t.index('.method static constructor <clinit>'))
    b=t.index('.end method',a)
    lines=['    .locals 3']
    for name,field in fields.items():
        d,r=re.search(r'val '+name+r' = LiquidMenuSpringSpec\(([^,]+), ([^)]+)\)',source).groups()
        assert 'Lf52;->'+field+':Lbh1;' in t[a:b]
        lines+=['    new-instance v0, Lbh1;', '    const v1, '+bits(d), '    const v2, '+bits(r),
                '    invoke-direct {v0, v1, v2}, Lbh1;-><init>(FF)V','    sput-object v0, Lf52;->'+field+':Lbh1;']
    lift=re.search(r'const val MinimumLiftSeconds = (\S+)',source)[1]
    assert bits(lift) in t[b:]
    tabs.write_text(t[:a]+'\n'.join(lines)+'\n    return-void\n'+t[b:])
    print('NavigationTabMotion source springs:',list(fields),'minimum lift',lift)

def alert():
    source=(folder.parent/'IosAlertMotion.kt').read_text()
    timing=source[source.index('    const val InitialScale'):source.index('    suspend fun animate')]
    timing=timing.replace('internal val Timing = Easing { fraction ->','fun timing(fraction: Float):Float { return')
    timing=timing.replace('return\n        when','return when')
    return '\nobject AlertTiming {\n'+timing+'}\n'
