"""Compile both clock adapters and render a synthetic wallpaper through the actual shared pass."""
from pathlib import Path
import numpy as np
import skia as sk

root = Path('app/src/main/java/com/backbar/crystal/xposed/glass')
def source(name):
    return (root / (name + '.kt')).read_text().split('"""')[1]

engine = source('LiquidGlassEngine')
w,h = 800,320
y,x = np.mgrid[:h,:w]
t = x*.014 + y*.009 + 1.8*np.sin(y*.019+x*.005)
wall = np.stack([42+31*np.cos(t)+110*(x/w)**3, 72+48*np.sin(t)+34*np.cos(3*t),
                 143+81*np.sin(t+.5), np.full_like(x,255)],axis=2).clip(0,255).astype('uint8')
def texture(pixels):
    return sk.Image.fromarray(pixels, colorType=sk.ColorType.kRGBA_8888_ColorType).makeShader(
        sk.TileMode.kClamp,sk.TileMode.kClamp,sk.SamplingOptions(sk.FilterMode.kLinear))

surface = sk.Surface(w,h)
canvas = surface.getCanvas()
canvas.clear(0)
font = sk.Font(sk.Typeface.MakeFromFile('app/src/main/assets/liquidbar/DMSans_400Regular.ttf'),290)
font.setEmbolden(True)
label = '10:08'
canvas.drawString(label,(w-font.measureText(label))/2,260,font,sk.Paint(Color=sk.ColorWHITE,AntiAlias=True))
glyph = surface.makeImageSnapshot().toarray()
alpha = glyph[:,:,3].astype(float)
soft = alpha.copy()
for axis in (0,1):
    soft = sum(np.roll(soft,i,axis) for i in range(-10,11))/21
mask = np.repeat(soft[:,:,None],4,axis=2).astype('uint8')
home,lock = texture(wall),texture(wall[:,::-1].copy())
for cover in (False, True):
    shader = source('ClockGlassMaterial' if cover else 'ClockGlassShader') + engine
    effect = sk.RuntimeEffect.MakeForShader(shader)
    def draw(amount,phase=0.):
        b = sk.RuntimeShaderBuilder(effect)
        b.setChild('clock',texture(glyph))
        b.setChild('mask',texture(mask))
        if cover:
            b.setChild('home',home)
            b.setChild('lock',lock)
            b.setUniform('phase',phase)
        else:
            b.setChild('wallpaper',home)
        for name,val in dict(maskOrigin=[0.,0.],maskScale=1.,maskRange=11.,edge=11.,
                             refraction=amount,reflection=1.,rim=1.,tint=.4).items():
            b.setUniform(name,val)
        dst = sk.Surface(w,h)
        dst.getCanvas().clear(0)
        paint = sk.Paint()
        paint.setShader(b.makeShader())
        dst.getCanvas().drawPaint(paint)
        return dst.makeImageSnapshot()
    image = draw(19.)
    pixels = image.toarray().astype(float)
    assert abs(pixels[:,:,3]-alpha).max() <= 1
    delta = abs(pixels-draw(0.).toarray())
    assert (delta[:,:,1]>5).sum()>500
    assert delta[soft==255].max()<=1
    if cover:
        mid = draw(19.,.5).toarray()
        assert abs(mid-pixels).mean()>1
        assert abs(mid-(pixels+draw(19.,1.).toarray())*.5).mean()<1
    else:
        canvas.drawImage(sk.Image.fromarray(wall,colorType=sk.ColorType.kRGBA_8888_ColorType),0,0)
        canvas.drawImage(image,0,0)
        surface.makeImageSnapshot().save('clock-preview.png',sk.kPNG)
    print('Clock glass passed',cover,delta.max())

for level in (0,128,255):
    wall[:,:,:3] = level
    home = texture(wall)
    frame = draw(19.).toarray(alphaType=sk.AlphaType.kPremul_AlphaType).astype(float)
    assert (frame[alpha==0]==0).all()
    assert (frame[:,:,:3]<=frame[:,:,3:]+1).all()
    assert abs(frame[soft==255,1].mean()-level)>45
