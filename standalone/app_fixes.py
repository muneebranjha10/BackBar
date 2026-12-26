"""Small patches against the hash-checked standalone archive, before assembly."""
import re

def replace_body(path,signature,body):
    data=path.read_text()
    pattern=r'(?m)^\.method [^\n]* '+re.escape(signature)+r'\n[\s\S]*?^\.end method'
    found,=re.finditer(pattern,data)
    header=found[0].splitlines()[0].replace(' bridge ',' ')
    path.write_text(data[:found.start()]+header+'\n'+body.strip('\n')+'\n.end method'+data[found.end():])

def install(first,wa):
    # The native layout already reserves space for the sender. A second negative
    # margin plus a LeadingMarginSpan reflows on every WhatsApp text rebind.
    home=wa/'LtWaHome.smali'
    text=home.read_text()
    call='    invoke-direct {v0, v2, v5, v1}, LLtWaHome;->flow(Landroid/widget/TextView;Landroid/view/ViewGroup;Landroid/view/View;)V'
    assert text.count(call)==1
    home.write_text(text.replace(call,'    # Use the measured preview column, keeping two-line ellipsis.'))

    # Retain chat accent lookup for the recording draft. Leave the microphone,
    # its background, long-press and send transition to one native container.
    talk=wa/'LtWaTalk.smali'
    marker='.field private disc:Landroid/graphics/drawable/Drawable;'
    assert talk.read_text().count(marker)==1
    talk.write_text(talk.read_text().replace(marker,marker+'\n'+marker.replace('disc:', 'accentSource:')))
    replace_body(wa/'LtWaTalk.smali','record(Landroid/view/ViewGroup;Landroid/view/View;ZII)V',"""
    .locals 2
    const-string v0, "send_container"
    invoke-static {p2, v0}, LLtWaTalk;->find(Landroid/view/View;Ljava/lang/String;)Landroid/view/View;
    move-result-object v0
    if-eqz v0, :done
    invoke-virtual {v0}, Landroid/view/View;->getBackground()Landroid/graphics/drawable/Drawable;
    move-result-object v0
    if-eqz v0, :done
    iget-object v1, p0, LLtWaTalk;->accentSource:Landroid/graphics/drawable/Drawable;
    if-eq v0, v1, :done
    iput-object v0, p0, LLtWaTalk;->accentSource:Landroid/graphics/drawable/Drawable;
    invoke-virtual {v0}, Landroid/graphics/drawable/Drawable;->getCurrent()Landroid/graphics/drawable/Drawable;
    move-result-object v0
    invoke-static {v0}, LLtWaBubble;->main(Landroid/graphics/drawable/Drawable;)I
    move-result v0
    iput v0, p0, LLtWaTalk;->fill:I
    :done
    return-void
""")
    # Use the module's existing auto-collapse switch, gesture handling, spring
    # and page-exit reset. The media adapter recognizes clips_tab by resource.
    hook='io/github/offlineglass/hook/'
    ig=first/hook/'adapters/instagram'
    replace_body(ig/'InstagramAdapter.smali','pageFeedCollapseEnabled(Lkp0;)Ljava/lang/Boolean;',"""
    .locals 1
    iget-boolean v0, p1, Lkp0;->G0:Z
    invoke-static {v0}, Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;
    move-result-object v0
    return-object v0
""")
    page='L'+hook+'navigation/FeedCollapsePage;'
    media='L'+hook+'adapters/instagram/InstagramMedia;'
    state='L'+hook+'adapters/instagram/InstagramNavigationState;'
    replace_body(ig/'InstagramNavigationState.smali','feedCollapsePage(L'+hook+'GlassHostLayout;)'+page,f"""
    .locals 4
    iget-object v0, p0, {state}->media:{media}
    invoke-virtual {{v0}}, {media}->getReels()Z
    move-result v0
    if-eqz v0, :full
    const-string v1, "clips_tab"
    const-wide/16 v2, 0x2ee
    invoke-static {{v2, v3}}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;
    move-result-object v2
    const/4 v3, 0x1
    new-instance v0, {page}
    invoke-direct {{v0, v1, v2, v3}}, {page}-><init>(Ljava/lang/Object;Ljava/lang/Long;Z)V
    return-object v0
    :full
    const/4 v0, 0x0
    return-object v0
""")
