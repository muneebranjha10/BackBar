"""Compile the native AGSL adapters and verify their color transfer on Skia."""
from pathlib import Path
import struct
import numpy as np
import skia

root = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/backbar/crystal'


def shaders(relative):
    return (root / relative).read_text().split('"""')[1::2]


lens, ambient = shaders('xposed/systemui/NativeToggleShaders.kt')
for source in (lens, ambient, *shaders('xposed/glass/LiquidGlassShader.kt'),
               *shaders('ui/components/MeshBackground.kt')):
    skia.RuntimeEffect.MakeForShader(source)

# With a uniform source, displacement must preserve every premultiplied channel.
for alpha in (0., .5, 1.):
    sample = 'half4 sampleTrack(float2 p) {return half4(.8,.4,.2,1.)*half(%s);}' % alpha
    shader = lens.replace('uniform shader content;', sample).replace('content.eval(', 'sampleTrack(')
    effect = skia.RuntimeEffect.MakeForShader(shader)
    for density in (1, 2, 3, 4):
        w, h = 37 * density, 24 * density
        for lift in (.002, .25, .75, 1.):
            surface = skia.Surface(w, h)
            uniforms = struct.pack('12f', w, h, 0, 0, *([h / 2] * 4),
                                   5 * density * lift, -10 * density * lift, 0, 1)
            paint = skia.Paint()
            paint.setShader(effect.makeShader(skia.Data.MakeWithCopy(uniforms)))
            surface.getCanvas().drawPaint(paint)
            px = surface.makeImageSnapshot().toarray(colorType=skia.ColorType.kRGBA_8888_ColorType,
                                                     alphaType=skia.AlphaType.kPremul_AlphaType)
            target = np.array([.8, .4, .2, 1.]) * 255 * alpha
            assert np.max(np.abs(px - target)) <= 2, (density, lift, alpha, px[0, 0])
print('Native shaders compiled. All 48 switch color checks passed.')
