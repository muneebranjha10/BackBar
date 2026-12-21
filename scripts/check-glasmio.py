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

# The lock card and back gesture use the same material with different frost.
# Check the actual AGSL against a patterned wallpaper at multiple densities.
material, = shaders('xposed/glass/LiquidGlassShader.kt')
pattern = """
half4 wallpaper(float2 p) {
    float v = .45 + .32 * sin(p.x * .9) * cos(p.y * .83);
    return half4(v, v, v, 1.);
}
"""
src = material.replace('uniform shader image;', pattern).replace('image.eval(', 'wallpaper(')
effect = skia.RuntimeEffect.MakeForShader(src)
for density in (1, 2, 3, 4):
    w, h = 160 * density, 56 * density
    def render(frost, bend):
        values = [0, 0, w, h, *([h / 2] * 4), bend, 10*density, .035, 1,
                  1.6, 0, 1, .35, 1, .04, .05, .07, .25, 0, 0,
                  *([0]*8), -.6, -.8, frost]
        data = skia.Data.MakeWithCopy(struct.pack(f'{len(values)}f', *values))
        paint = skia.Paint()
        paint.setShader(effect.makeShader(data))
        surface = skia.Surface(w, h)
        surface.getCanvas().drawPaint(paint)
        pixels = surface.makeImageSnapshot().toarray()
        assert pixels[:, :, 3].min() == 255
        return pixels[:, :, 1].astype(float)
    clear = render(0, 10*density)
    flat = render(0, 0)
    frost = render(6*density, 10*density)
    center = np.s_[h//3:2*h//3, w//3:2*w//3]
    assert np.array_equal(flat[center], clear[center])
    assert np.abs(clear[:4*density, w//3:2*w//3] - flat[:4*density, w//3:2*w//3]).mean() > 2
    assert frost[center].std() < clear[center].std() * .9
print('Back gesture and card refraction, alignment and frost checks passed.')
