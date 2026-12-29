"""Compile-only declarations. No placeholder classes are packaged."""
import re,struct
from pathlib import Path
HERE=Path(__file__).resolve().parent
ADAPTERS="io.github.offlineglass.hook.adapters"
def stubs(folder):
    for path in (HERE.parent/'music336'/'stubs').glob('*.java'):
        if path.name=='YouTubeAdapter.java':continue
        s=path.read_text()
        if path.stem=='GlassHostLayout':
            s=s.rstrip()[:-1]+'''public native abi.kp0 getConfig$app();
            public native boolean getAdapterNavigationAnimationRunning$app(); }'''
        if path.stem=='AdapterNavigationFrame':
            s=s.rstrip()[:-1]+'''public native float getNavigationOpticalMix(); }'''
        (folder/path.name).write_text(s)
    def declare(name,s,package=ADAPTERS+'.youtube'):
        (folder/(name+'.java')).write_text('package '+package+';\n'+s)
    for k in ('j30','kp0'):declare(k,'public final class '+k+' {}','abi')
    declare('jk0','public interface jk0 { Object invoke(Object label); }','abi')
    declare('yj0','public interface yj0 { Object invoke(); }','abi')
    for k in ('OpticalCaptureGeometry','OpticalSurfaceLayout'):declare(k,'public final class '+k+' {}',ADAPTERS)
    getters=sorted(set(re.findall(r'YT\.(get\w+)\(\)',(HERE/'MusicTabs.java').read_text())))
    declare('YouTubeAdapter','import '+ADAPTERS+'''.*;
        public final class YouTubeAdapter {
          public static YouTubeAdapter INSTANCE;
          public native OpticalCaptureGeometry opticalCaptureGeometry(int a,int b,int c,int d,int e,int f,int g);
          public native OpticalSurfaceLayout opticalSurfaceLayout(int a,int b,int c,int d,int e,int f,int g);
        '''+''.join('public native boolean '+g+'();\n' for g in getters)+'}')
    declare('YouTubePivotBinding','''import android.view.ViewGroup;
        import android.widget.*;
        public final class YouTubePivotBinding {
          public YouTubePivotBinding(ViewGroup nav,ViewGroup row,java.util.List entries,abi.j30 marker){}
          public static final class Entry {
            public Entry(int slot,ViewGroup cell,ImageView icon,String label,TextView text){}
          }
        }''')
    declare('YouTubeTabsRenderer','''import android.graphics.Canvas;
        public final class YouTubeTabsRenderer {
          public native void clear();
          public native Boolean getOpticalSelected();
          public native void setOpticalSelected(Boolean selected);
          public native boolean drawSlot(Canvas c,YouTubePivotBinding binding,int i,float x,float y,float scale,
             abi.kp0 config,Boolean selected,boolean dark,boolean icons,abi.jk0 labels,float amount,Integer accent);
        }''')

def resolve_types(path):
    # Java cannot import default-package classes from named packages. Remap
    # only our four compile-time names to the real module descriptors.
    data=path.read_bytes()
    assert data[:4]==bytes.fromhex('cafebabe')
    out=bytearray(data[:10])
    i=10; k=1
    while k<int.from_bytes(data[8:10],'big'):
        tag=data[i];i+=1;k+=1;out.append(tag)
        if tag==1:
            n=int.from_bytes(data[i:i+2],'big');i+=2
            val=data[i:i+n];i+=n
            for key in (b'jk0',b'yj0',b'kp0',b'j30'):
                val=val.replace(b'abi/'+key,key)
            out.extend(struct.pack('>H',len(val))+val)
        else:
            size={3:4,4:4,5:8,6:8,7:2,8:2,9:4,10:4,11:4,12:4,15:3,16:2,17:4,18:4,19:2,20:2}[tag]
            out.extend(data[i:i+size]);i+=size
            if tag in (5,6):k+=1
    out.extend(data[i:])
    assert b'abi/' not in out
    path.write_bytes(out)
