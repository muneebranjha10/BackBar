from pathlib import Path
import numpy as np, skia, struct
glass = Path("app/src/main/java/com/backbar/crystal/assistant/ReplySheet.kt").read_text().split('"""')[1]
skia.RuntimeEffect.MakeForShader(glass)
src = glass.replace("uniform shader content;", """half4 sampleBackdrop(float2 p) {
    return half4(.5+.45*sin(.25*p.x),.5+.45*cos(.32*p.y),.1,1.);
}""").replace("content.eval(","sampleBackdrop(")
effect = skia.RuntimeEffect.MakeForShader(src)
def follow(radius):
    s = skia.Surface(400,96)
    p = skia.Paint()
    p.setShader(effect.makeShader(skia.Data.MakeWithCopy(struct.pack('5f',200,48,184,radius,8))))
    s.getCanvas().drawPaint(p)
    return s.makeImageSnapshot().toarray().astype(float)
delta = abs(follow(22)-follow(0))
assert delta[:24].max()==0 and delta[72:].max()==0
for l,r in [(16,60),(68,332),(340,384)]:
    assert delta[:,l:r].max()>50
assert delta[:,60:68].max()==0 and delta[:,332:340].max()==0
print("Follow-up shader displaces all three lenses and leaves gaps clear")
