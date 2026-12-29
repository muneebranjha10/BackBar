from pathlib import Path
import re
f=Path("decoded/smali/io/github/offlineglass/hook/GlassHostLayout.smali")
s=f.read_text()
H='Lio/github/offlineglass/hook/GlassHostLayout;'
D='Ltabs/samsung324/Dock;'
def once(a,b):
    global s
    assert s.count(a)==1,a
    s=s.replace(a,b)
a='.field private chrome317:Ltabs/samsung321/SamsungBar;'
once(a,a+'\n.field private dock324:Landroid/view/View;\n.field private failed324:Z')
a='    :chrome_done\n'
once(a,'''    sget v2, Landroid/os/Build$VERSION;->SDK_INT:I
    const/16 v3, 0x22
    if-lt v2, v3, :chrome_done
    iget-boolean v0, p0, @->failed324:Z
    if-nez v0, :chrome_done
    :try_start_dock324
    iget-object v0, p0, @->dock324:Landroid/view/View;
    if-nez v0, :bound324
    new-instance v0, %
    invoke-direct {v0,p0}, %-><init>(Landroid/widget/FrameLayout;)V
    iput-object v0, p0, @->dock324:Landroid/view/View;
    :bound324
    check-cast v0, %
    iget v2, p0, @->slotCount:I
    iget v3, p0, @->selectedIndex:I
    invoke-virtual {p0}, @->isDarkGlass$app()Z
    move-result v4
    invoke-virtual {v0,v1,v2,v3,v4}, %->updateDock(Landroid/view/ViewGroup;IIZ)V
    :try_end_dock324
    .catch Ljava/lang/Throwable; {:try_start_dock324 .. :try_end_dock324} :catch_dock324
    goto :chrome_done
    :catch_dock324
    move-exception v0
    const/4 v2, 0x1
    iput-boolean v2, p0, @->failed324:Z
    const-string v2, "Liquid324"
    const-string v3, "Component setup failed"
    invoke-static {v2,v3,v0}, Landroid/util/Log;->e(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I
'''.replace('@',H).replace('%',D)+a)
a='    invoke-virtual {v0,p0,p1}, Ltabs/samsung321/SamsungBar;->clip(Landroid/view/View;Landroid/graphics/Canvas;)I'
once(a,'''    iget-object v2, p0, @->dock324:Landroid/view/View;
    if-eqz v2, :oldDraw324
    check-cast v2, %
    invoke-virtual {v2}, %->liveDock()Z
    move-result v3
    if-eqz v3, :oldDraw324
    invoke-virtual {p0}, Landroid/view/View;->getDrawingTime()J
    move-result-wide v3
    invoke-virtual {p0,p1,v2,v3,v4}, @->drawChild(Landroid/graphics/Canvas;Landroid/view/View;J)Z
    return-void
    :oldDraw324
'''.replace('@',H).replace('%',D)+a)
i=s.index('.method public dispatchTouchEvent(Landroid/view/MotionEvent;)Z')
j=s.index('    move-object/from16 v1, p1',i)+len('    move-object/from16 v1, p1')
s=s[:j]+'''
    iget-object v2, v0, @->dock324:Landroid/view/View;
    if-eqz v2, :oldTouch324
    check-cast v2, %
    invoke-virtual {v2}, %->liveDock()Z
    move-result v3
    if-eqz v3, :oldTouch324
    invoke-virtual {v2,v1}, Landroid/view/View;->dispatchTouchEvent(Landroid/view/MotionEvent;)Z
    move-result v2
    return v2
    :oldTouch324
'''.replace('@',H).replace('%',D)+s[j:]
a='.method public onDetachedFromWindow()V\n    .locals 13'
once(a,a+'''
    iget-object v0, p0, @->dock324:Landroid/view/View;
    if-eqz v0, :noDock324
    check-cast v0, %
    invoke-virtual {v0}, %->disposeDock()V
    const/4 v0, 0x0
    iput-object v0, p0, @->dock324:Landroid/view/View;
    :noDock324
'''.replace('@',H).replace('%',D))
s+="""
.method public final tab324(I)V
    .locals 1
    if-ltz p1, :done
    iget v0, p0, @->slotCount:I
    if-ge p1, v0, :done
    invoke-direct {p0,p1}, @->performNavigationSelectionNow(I)V
    invoke-virtual {p0}, Landroid/view/View;->invalidate()V
    :done
    return-void
.end method

.method public final scene324(Landroid/graphics/Canvas;Landroid/graphics/RectF;)V
    .locals 0
    invoke-direct {p0,p1,p2}, @->drawBackdropContent(Landroid/graphics/Canvas;Landroid/graphics/RectF;)V
    return-void
.end method
""".replace('@',H)
assert s.index('->primaryNavigationHost:Z',s.index('.method private static final onAttachedToWindow$lambda$4$0('))<s.index('    :bound324')

# Dispose the old shared panel once the Compose child can draw.
a='.method private final getUsesSharedGlasmio()Z\n    .locals 2'
once(a,a+'''
    iget-object v0, p0, @->dock324:Landroid/view/View;
    if-eqz v0, :legacyPanel324
    check-cast v0, %
    invoke-virtual {v0}, %->liveDock()Z
    move-result v0
    if-eqz v0, :legacyPanel324
    const/4 v0, 0x0
    return v0
    :legacyPanel324
'''.replace('@',H).replace('%',D))
a='    :try_end_dock324'
once(a,'''    iget-object v2, p0, @->sharedGlass:Lio/github/offlineglass/hook/glasmio/GlasmioPanel;
    if-eqz v2, :try_end_dock324
    invoke-virtual {v0}, %->liveDock()Z
    move-result v2
    if-eqz v2, :try_end_dock324
    invoke-direct {p0}, @->syncGlasmio()V
'''.replace('@',H).replace('%',D)+a)
f.write_text(s)
