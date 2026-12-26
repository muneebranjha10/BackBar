"""Schedule navigation discovery on measured layouts and bound fallback work."""

HOOK='io/github/offlineglass/hook/'
SESSION='L'+HOOK+'ScannerSession;'
DELAYS=(0,48,128,300,650,1500,3000)

def install(first):
    path=first/HOOK/'ScannerSession.smali'
    text=path.read_text()
    def once(old,new):
        nonlocal text
        assert text.count(old)==1,old
        text=text.replace(old,new)
    once('.field private installed:Z',''' .field private installed:Z
.field private pendingScan:Ljava/lang/Runnable;
.field private firstLayoutPending:Z
.field private fastUntil:J'''.lstrip())

    # One shared callback per resume. Cancel stale callbacks before scheduling,
    # after installation, and on disposal. The original listener stays installed
    # to recover when Samsung recreates its navigation strip.
    start=text.index('    const-wide/16 v2, 0x0',text.index('.method public final scheduleScans()V'))
    end=text.index('    :cond_2',start)
    assert '0x5dc' in text[start:end] and '0xbb8' in text[start:end]
    posts=[]
    for delay in DELAYS:
        posts.append(f"""    const-wide/16 v3, {hex(delay)}
    invoke-virtual {{v0, v2, v3, v4}}, Landroid/view/View;->postDelayed(Ljava/lang/Runnable;J)Z""")
    text=text[:start]+f"""    invoke-direct {{p0, v0}}, {SESSION}->cancelPending(Landroid/view/View;)V
    const/4 v2, 0x1
    iput-boolean v2, p0, {SESSION}->firstLayoutPending:Z
    invoke-static {{}}, Landroid/os/SystemClock;->uptimeMillis()J
    move-result-wide v3
    const-wide/16 v5, 0x258
    add-long/2addr v3, v5
    iput-wide v3, p0, {SESSION}->fastUntil:J
    new-instance v2, L{HOOK}d;
    invoke-direct {{v2, v1}}, L{HOOK}d;-><init>(I)V
    iput-object p0, v2, L{HOOK}d;->e:{SESSION}
    invoke-static {{}}, Ljava/lang/invoke/VarHandle;->storeStoreFence()V
    iput-object v2, p0, {SESSION}->pendingScan:Ljava/lang/Runnable;
"""+'\n'.join(posts)+'\n'+text[end:]
    text+=f"""
.method private cancelPending(Landroid/view/View;)V
    .locals 1
    iget-object v0, p0, {SESSION}->pendingScan:Ljava/lang/Runnable;
    if-eqz v0, :done
    invoke-virtual {{p1,v0}}, Landroid/view/View;->removeCallbacks(Ljava/lang/Runnable;)Z
    const/4 v0, 0x0
    iput-object v0, p0, {SESSION}->pendingScan:Ljava/lang/Runnable;
    :done
    return-void
.end method
"""
    dispose=text.index('.method public final dispose()V')
    idx=text.index('    iget-object v1, p0, '+SESSION+'->listener:',dispose)
    text=text[:idx]+f'    invoke-direct {{p0, v0}}, {SESSION}->cancelPending(Landroid/view/View;)V\n'+text[idx:]
    # A zero-size decor is not a failed scan. Let the first measured layout
    # attempt discovery immediately, regardless of earlier timer activity.
    scan=text.index('.method private final scan()V')
    idx=text.index('    :cond_4',scan)
    end=text.index('\n',idx)
    assert 'NavigationFinder;' in text[end:end+250]
    text=text[:end]+f"""
    invoke-virtual {{v0}}, Landroid/view/View;->isLaidOut()Z
    move-result v1
    if-eqz v1, :cond_7
    invoke-virtual {{v0}}, Landroid/view/View;->getWidth()I
    move-result v1
    if-lez v1, :cond_7
    invoke-virtual {{v0}}, Landroid/view/View;->getHeight()I
    move-result v1
    if-lez v1, :cond_7
    move-object v7, v0
"""+text[end:]
    once('.method private final scan()V\n    .locals 7','.method private final scan()V\n    .locals 8')
    anchor='    iput-boolean v0, p0, '+SESSION+'->installed:Z'
    assert text[scan:text.index('.end method',scan)].count(anchor)==1
    text=text[:scan]+text[scan:].replace(anchor,anchor+f"""
    if-eqz v0, :cond_7
    invoke-direct {{p0, v7}}, {SESSION}->cancelPending(Landroid/view/View;)V""",1)
    layout=text.index('.method private static final scheduleScans$lambda$1(')
    idx=text.index('    invoke-static {}, Landroid/os/SystemClock;->uptimeMillis()J',layout)
    end=text.index('    cmp-long v0, v0, v3',idx)
    assert '0x12c' in text[idx:end]
    text=text[:idx]+f"""    iget-boolean v0, p0, {SESSION}->firstLayoutPending:Z
    if-eqz v0, :timed
    const/4 v0, 0x0
    iput-boolean v0, p0, {SESSION}->firstLayoutPending:Z
    invoke-direct {{p0}}, {SESSION}->scan()V
    return-void
    :timed
    invoke-static {{}}, Landroid/os/SystemClock;->uptimeMillis()J
    move-result-wide v0
    iget-wide v3, p0, {SESSION}->fastUntil:J
    cmp-long v2, v0, v3
    iget-wide v3, p0, {SESSION}->lastScan:J
    sub-long/2addr v0, v3
    const-wide/16 v3, 0x12c
    if-gez v2, :steady
    const-wide/16 v3, 0x30
    :steady
    const/4 v2, 0x1
"""+text[end:]

    # A splash layout may be followed by the actual tabs just after a retry.
    # Coalesce changes on the existing recovery runnable, with a small budget.
    once('.field private fastUntil:J','.field private fastUntil:J\n.field private earlyBudget:I')
    anchor='    iput-wide v3, p0, '+SESSION+'->fastUntil:J'
    once(anchor,anchor+f"""
    const/4 v2, 0x5
    iput v2, p0, {SESSION}->earlyBudget:I""")
    layout=text.index('.method private static final scheduleScans$lambda$1(')
    idx=text.index('    sget-object v0, Lio/github/offlineglass/hook/adapters/TargetAdapterRegistry;',layout)
    text=text[:idx]+f"""    iget v0, p0, {SESSION}->earlyBudget:I
    if-lez v0, :ordinary_recovery
    invoke-static {{}}, Landroid/os/SystemClock;->uptimeMillis()J
    move-result-wide v0
    iget-wide v3, p0, {SESSION}->fastUntil:J
    sub-long/2addr v0, v3
    const-wide/16 v3, 0x3e8
    cmp-long v0, v0, v3
    if-gez v0, :ordinary_recovery
    iget v0, p0, {SESSION}->earlyBudget:I
    add-int/lit8 v0, v0, -0x1
    iput v0, p0, {SESSION}->earlyBudget:I
    const-wide/16 v3, 0x30
    goto :post_recovery
    :ordinary_recovery
"""+text[idx:]
    anchor='    iput-boolean v2, p0, '+SESSION+'->recoveryScanPending:Z'
    once(anchor,'    const-wide/16 v3, 0x136\n    :post_recovery\n'+anchor)
    once('    const-wide/16 v1, 0x136','    move-wide v1, v3')
    path.write_text(text)
