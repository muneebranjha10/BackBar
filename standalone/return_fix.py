"""Gallery-only refresh when the row, visibility or window changes."""
def install(d):
    folder=d/'io/github/offlineglass/hook'
    path=folder/'GlassHostLayout.smali'
    cls='Lio/github/offlineglass/hook/GlassHostLayout;'
    s=path.read_text()
    def add(anchor,body):
        nonlocal s
        assert s.count(anchor)==1,anchor
        s=s.replace(anchor,anchor+'\n'+body)
    add('.field private navigationSource:Landroid/view/ViewGroup;', '.field private galleryRowStamp:I')
    add('    invoke-direct {p0}, '+cls+'->maybeReloadConfig()V',
        '    invoke-direct {p0}, '+cls+'->refreshGalleryRow()V')
    for sig in ['onWindowVisibilityChanged(I)V','onVisibilityAggregated(Z)V','onWindowFocusChanged(Z)V']:
        anchor='    invoke-super {p0, p1}, Landroid/view/View;->'+sig
        add(anchor,'    invoke-direct {p0}, '+cls+'->resetGalleryRow()V')
    s+=f"""
.method private final resetGalleryRow()V
    .locals 1
    iget v0, p0, {cls}->galleryRowStamp:I
    if-eqz v0, :done
    const/4 v0, 0x0
    iput v0, p0, {cls}->galleryRowStamp:I
    invoke-virtual {{p0}}, Landroid/view/View;->postInvalidateOnAnimation()V
    :done
    return-void
.end method

.method private final refreshGalleryRow()V
    .locals 4
    invoke-direct {{p0}}, {cls}->getTargetAdapter()Lio/github/offlineglass/hook/adapters/TargetAdapter;
    move-result-object v0
    instance-of v0, v0, Lio/github/offlineglass/hook/adapters/samsung_gallery/NativeAdapter;
    if-eqz v0, :done
    iget-object v0, p0, {cls}->navigationSource:Landroid/view/ViewGroup;
    if-eqz v0, :gone
    invoke-virtual {{v0}}, Landroid/view/View;->isShown()Z
    move-result v1
    if-eqz v1, :gone
    invoke-virtual {{v0}}, Landroid/view/View;->getWidth()I
    move-result v1
    if-lez v1, :gone
    invoke-virtual {{v0}}, Landroid/view/ViewGroup;->getChildCount()I
    move-result v1
    iget v2, p0, {cls}->slotCount:I
    if-ne v1, v2, :gone
    const/4 v2, 0x3
    if-lt v1, v2, :gone
    const/4 v2, 0x0
    invoke-virtual {{v0,v2}}, Landroid/view/ViewGroup;->getChildAt(I)Landroid/view/View;
    move-result-object v1
    invoke-static {{v1}}, Ljava/lang/System;->identityHashCode(Ljava/lang/Object;)I
    move-result v1
    iget v2, p0, {cls}->galleryRowStamp:I
    if-eq v1, v2, :done
    iput v1, p0, {cls}->galleryRowStamp:I
    invoke-virtual {{p0}}, {cls}->invalidateLiveSceneOnReturn$app()V
    invoke-virtual {{p0}}, {cls}->invalidateProjectionCache()V
    invoke-virtual {{p0}}, {cls}->invalidateNavigationSnapshot$app()V
    const/4 v1, 0x3
    new-array v1, v1, [J
    fill-array-data v1, :times
    const-string v2, "gallery-return"
    invoke-direct {{p0,v1,v2}}, {cls}->scheduleOpticalPipelineRefresh([JLjava/lang/String;)V
    return-void
    :gone
    const/4 v1, 0x0
    iput v1, p0, {cls}->galleryRowStamp:I
    :done
    return-void
    :times
    .array-data 8
        0x20
        0xa0
        0x1e0
    .end array-data
.end method
"""
    path.write_text(s)
