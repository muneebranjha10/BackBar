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
once(B+'->update(Landroid/view/View;Landroid/view/ViewGroup;)V',B+'->sync(Landroid/view/View;Landroid/view/ViewGroup;)V')
once(B+'->restore()V',B+'->detach()V')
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
# Exclude only the collapsed native view from the host's ancestor check.
# A real hidden screen or parent must still suppress the glass bar.
i=s.index('.method private final ancestorsAreVisible(')
section=s[i:s.index('.end method',i)]
new=section.replace('.locals 3',f'''.locals 4
    iget-object v3, p0, {H}->chrome317:{B}''')
a='    invoke-virtual {p1}, Landroid/view/View;->getVisibility()I'
assert new.count(a)==1
new=new.replace(a,f'''    if-eqz v3, :read321
    invoke-virtual {{v3,p1}}, {B}->isCollapsed(Landroid/view/View;)Z
    move-result v1
    if-nez v1, :cond_1
    :read321
'''+a)
once(section,new)
a='    const/4 v4, 0x4\n\n    .line'
i=s.index('    :goto_3',s.index('    :chrome_done'))
j=s.index('    if-eq v3, v4, :cond_7',i)
assert j-i<1800
s=s[:j]+f'''    iget-object v5, p0, {H}->chrome317:{B}
    if-eqz v5, :legacy321
    invoke-virtual {{v5,v2}}, {B}->isCollapsed(Landroid/view/View;)Z
    move-result v5
    if-nez v5, :cond_7
    :legacy321
'''+s[j:]
# Keep the old alpha-based suppressors away from the Samsung source.
# Use the Android visibility path only while the replacement owns that row.
i=s.index('    :chrome_done')
j=s.index('.end method',i)
pre=s[i:j]
def guard(m):
    guard.index+=1
    label=':keepNative321_'+str(guard.index)
    return f'''    iget-object v5, p0, {H}->chrome317:{B}
    if-eqz v5, {label}_normal
    invoke-virtual {{v5}}, {B}->active()Z
    move-result v5
    if-nez v5, {label}
    {label}_normal
{m.group(0)}
    {label}'''
guard.index=0
# v5 is scratch at each call site. Preserve the receiver and arguments.
pat=r'    invoke-(?:interface|direct) [^\n]+(?:->suppressNative(?:ChromeEarly|Chrome|BottomChrome|BottomChromeOnRebind|RedrawnBottomBar)|AppNativeChromeController;->update)\([^\n]+'
pre=re.sub(pat,guard,pre)
print('Legacy suppressors guarded',guard.index)
assert guard.index==7
s=s[:i]+pre+s[j:]
Path('decoded/'+file).write_text(s)
# 9.2.10.3040 nests navigation_bar beneath navigation_bar_wrapper in one
# variant. The stock recursive search already supports both, but used to
# return before searching whenever the semantic model had not arrived.
adapter=Path('decoded/smali/io/github/offlineglass/hook/adapters/spotify')
sf=adapter/'SpotifyAdapter.smali'
st=adapter/'SpotifyNavigationState.smali'
native=adapter/'SpotifyNativeTabs.smali'
nativeText=native.read_text()
indices=nativeText.split('.method public final indices()')[1].split('.end method')[0]
assert all(x in indices for x in ('renderedIndices','premiumAvailable','createEnabled'))
s=sf.read_text()
i=s.index('.method public findNavigation(Landroid/view/View;')
j=s.index('.end method',i)
section=s[i:j]
assert '->getLayoutKnown()Z' in section and '->findFirst(' in section
assert '"navigation_bar"' in s and 'MainLayoutContentContainerView"' in s
# Continue through the normal attached, visible, measured portrait matcher.
# Keep the original landscape path gated until the model is known.
gate=r'(if-nez p0, :cond_0(?:\s|\.line [0-9]+|#[^\n]*)+)(return-object p2)'
new,n=re.subn(gate,r'''\1invoke-virtual {p1}, Landroid/view/View;->getResources()Landroid/content/res/Resources;
    move-result-object v0
    invoke-virtual {v0}, Landroid/content/res/Resources;->getConfiguration()Landroid/content/res/Configuration;
    move-result-object v0
    iget v0, v0, Landroid/content/res/Configuration;->orientation:I
    const/4 v1, 0x1
    if-eq v0, v1, :cond_0
    \2''',section)
assert n==1
marker='    new-instance p1, Lio/github/offlineglass/hook/NavigationCandidate;'
assert new.count(marker)==1
# Keep a weak reference only, as the activity can be destroyed on rotation.
new=new.replace(marker,'''    new-instance v0, Ljava/lang/ref/WeakReference;
    invoke-direct {v0,p0}, Ljava/lang/ref/WeakReference;-><init>(Ljava/lang/Object;)V
    sput-object v0, Lio/github/offlineglass/hook/adapters/spotify/SpotifyAdapter;->matched323:Ljava/lang/ref/WeakReference;\n'''+marker)
once(section,new)
i=re.search(r'(?m)^\.field ',s).start()
s=s[:i]+'.field public static volatile matched323:Ljava/lang/ref/WeakReference;\n'+s[i:]
sf.write_text(s)
# Preserve normal indices as soon as Spotify publishes them. During initial
# loading only a verified, attached navigation container enables fallback.
s=nativeText
i=s.index('.method public final getLayoutKnown()Z')
section=s[i:s.index('.end method',i)]
assert section.count('const/4 p0, 0x0')==1
new=section.replace('const/4 p0, 0x0','''sget-object p0, Lio/github/offlineglass/hook/adapters/spotify/SpotifyAdapter;->matched323:Ljava/lang/ref/WeakReference;
    if-eqz p0, :unknown323
    invoke-virtual {p0}, Ljava/lang/ref/WeakReference;->get()Ljava/lang/Object;
    move-result-object p0
    check-cast p0, Landroid/view/ViewGroup;
    if-eqz p0, :unknown323
    invoke-virtual {p0}, Landroid/view/View;->isAttachedToWindow()Z
    move-result p0
    return p0
    :unknown323
    const/4 p0, 0x0''')
once(section,new)
native.write_text(s)
print('Spotify portrait matcher, optional tab flags and native model precedence checked')
