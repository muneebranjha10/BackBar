from pathlib import Path
import zipfile, struct, re
base='Liquid-Bar-Tabs-3.2.0.apk'
H='Lio/github/offlineglass/hook/GlassHostLayout;'
B='Ltabs/samsung321/SamsungBar;'
file='smali/'+H[1:-1]+'.smali'
with zipfile.ZipFile('Liquid-Bar-Tabs-3.2.0-source-patch.zip') as z:
    s=z.read('overlay/'+file).decode()
assert s.count('Ltabs/Chrome;')==10
s=s.replace('Ltabs/Chrome;',B)
def once(a,b):
    global s
    assert s.count(a)==1,a
    s=s.replace(a,b)
a='.method public draw(Landroid/graphics/Canvas;)V\n    .locals 2'
once(a,a[:-1]+'10')
fields=['indicatorPosition','indicatorScaleX','indicatorScaleY','pressProgress']
data=['x','sx','sy','lift']
start=f'''    iget v2, p0, {H}->dragTarget:F
    iget-boolean v3, p0, {H}->touching:Z
    iget v4, p0, {H}->slotCount:I
    invoke-virtual {{v0,p0,v2,v3,v4}}, {B}->frame(Landroid/view/View;FZI)Z
    move-result v5
    if-eqz v5, :draw321
'''
end='    if-eqz v5, :reset321\n'
for i,(field,key) in enumerate(zip(fields,data),6):
    start+=f'''    iget v{i}, p0, {H}->{field}:F
    iget v2, v0, {B}->{key}:F
    iput v2, p0, {H}->{field}:F
'''
    end+=f'    iput v{i}, p0, {H}->{field}:F\n'
# Initialize all saved registers on both paths for the ART verifier.
a='    move-result v1\n    invoke-super {p0,p1}, Landroid/view/View;->draw(Landroid/graphics/Canvas;)V\n    if-ltz v1, :exit320'
once(a,'    move-result v1\n'+''.join(f'    const/4 v{i}, 0x0\n' for i in range(6,10))+start+'''    :draw321
    invoke-super {p0,p1}, Landroid/view/View;->draw(Landroid/graphics/Canvas;)V
'''+end+'    :reset321\n    if-ltz v1, :exit320')
# Visibility checks for the retained source in Gallery refresh and click fallback only.
for method,reg,res,this in [('refreshGalleryRow()V','v0','v1','p0'),('performNavigationSelectionNow(I)V','v7','v8','v1')]:
    i=s.index('.method private final '+method)
    section=s[i:s.index('.end method',i)]
    a=f'    invoke-virtual {{{reg}}}, Landroid/view/View;->isShown()Z'
    assert section.count(a)==1
    extra=f'''    iget-object {res}, {this}, {H}->chrome317:{B}
    if-eqz {res}, :visible321
    invoke-virtual {{{res},{reg}}}, {B}->owns(Landroid/view/View;)Z
    move-result {res}
    if-nez {res}, :handled321
    :visible321
'''
    new=section.replace(a,extra+a)
    j=new.index('    move-result '+res,new.index(a))+len('    move-result '+res)
    once(section,new[:j]+'\n    :handled321'+new[j:])
Path('decoded/'+file).write_text(s)
