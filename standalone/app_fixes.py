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
    text=text.replace(call,'    # Keep the measured preview column.')
    # WhatsApp recycles the same holder for direct and group conversations.
    # Bypass typography, forced wrapping and FIRST_LINE gravity in both chat
    # modes even if the sender view is currently gone. Keep channel formatting.
    start=text.index('.method chat(Landroid/view/View;LLtWaHome$Look;)V')
    end=text.index('.end method',start)
    body=text[start:end]
    def guard(anchor, label, target):
        nonlocal body
        assert body.count(anchor)==1
        body=body.replace(anchor, f"""
    move-object/from16 v0, p2
    sget-object v2, LLtWaHome;->CHAT:LLtWaHome$Look;
    if-eq v0, v2, :native_{label}
    sget-object v2, LLtWaHome;->PICKING:LLtWaHome$Look;
    if-ne v0, v2, :style_{label}
    :native_{label}
    goto/16 :{target}
    :style_{label}
""" + anchor)
    guard('    instance-of v2, v5, Landroid/widget/TextView;','sender','cond_17')
    count='    invoke-static {v13}, LLtWaInbox;->count(Landroid/view/View;)Z'
    assert body.count(count)==1
    head,tail=body.split(count)
    body=tail
    guard('    instance-of v2, v6, Landroid/widget/TextView;','preview','cond_24')
    home.write_text(text[:start]+head+count+body+text[end:])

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

    direct_chat(first,wa)
    import startup
    startup.install(first)

def direct_chat(first,wa):
    # The normal navigation scan only accepts HomeActivity. A cold start via
    # a notification can precede both that scan and Application registration.
    coordinator=first/'io/github/offlineglass/hook/HookCoordinator.smali'
    text=coordinator.read_text()
    anchor='    invoke-direct {p0, p1, p2}, Lio/github/offlineglass/hook/HookCoordinator;->matchesActivity(Landroid/app/Activity;Ln83;)Z'
    assert text.count(anchor)==1
    coordinator.write_text(text.replace(anchor,"""    iget-object v0, p2, Ln83;->b:Ljava/lang/String;
    const-string v1, "com.whatsapp"
    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v0
    if-eqz v0, :normal_scan
    invoke-static {p1}, LLtThreads;->resumeDirectChat(Landroid/app/Activity;)V
    :normal_scan
"""+anchor))
    bridge=wa/'LtThreads.smali'
    assert 'resumeDirectChat' not in bridge.read_text()
    bridge.write_text(bridge.read_text()+"""
.method public static resumeDirectChat(Landroid/app/Activity;)V
    .locals 2
    :try_start
    if-eqz p0, :end
    invoke-virtual {p0}, Landroid/app/Activity;->isFinishing()Z
    move-result v0
    if-nez v0, :end
    invoke-virtual {p0}, Landroid/app/Activity;->isDestroyed()Z
    move-result v0
    if-nez v0, :end
    const-string v1, "com.whatsapp"
    invoke-virtual {p0}, Landroid/content/Context;->getPackageName()Ljava/lang/String;
    move-result-object v0
    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v0
    if-eqz v0, :end
    invoke-static {p0}, LLtWaTalk;->isConversation(Landroid/app/Activity;)Z
    move-result v0
    if-eqz v0, :end
    sget-object v0, Lio/github/offlineglass/hook/HookConfigReader;->INSTANCE:Lio/github/offlineglass/hook/HookConfigReader;
    invoke-virtual {v0, p0, v1}, Lio/github/offlineglass/hook/HookConfigReader;->read(Landroid/content/Context;Ljava/lang/String;)Lkp0;
    move-result-object v0
    iget-boolean v0, v0, Lkp0;->a:Z
    if-eqz v0, :end
    invoke-virtual {p0}, Landroid/app/Activity;->getApplication()Landroid/app/Application;
    move-result-object v0
    invoke-static {v0}, LLtWaText;->watch(Landroid/app/Application;)V
    invoke-virtual {p0}, Landroid/app/Activity;->getWindow()Landroid/view/Window;
    move-result-object v0
    if-eqz v0, :end
    invoke-virtual {v0}, Landroid/view/Window;->getDecorView()Landroid/view/View;
    move-result-object v0
    invoke-static {v0}, LLtWaTalk;->of(Landroid/view/View;)LLtWaTalk;
    move-result-object v0
    if-nez v0, :end
    invoke-static {p0}, LLtWaText;->fix(Landroid/content/Context;)V
    invoke-static {p0}, LLtWaTalk;->screen(Landroid/app/Activity;)V
    :try_end
    .catch Ljava/lang/Throwable; {:try_start .. :try_end} :failed
    :end
    return-void
    :failed
    move-exception v0
    const-string v1, "WhatsApp direct chat"
    invoke-static {v1, v0}, LLtThreads;->fail(Ljava/lang/String;Ljava/lang/Throwable;)V
    return-void
.end method
""")
    # Keep the existing tag and registration checks. Accept a Conversation
    # subclass as well, without styling unrelated activities or reading intents.
    talk=wa/'LtWaTalk.smali'
    code=talk.read_text()
    start=code.index('    invoke-virtual {p0}, Ljava/lang/Object;->getClass()',code.index('.method static screen('))
    end=code.index('    if-nez v0, :cond_1',start)
    assert '"com.whatsapp.Conversation"' in code[start:end]
    talk.write_text(code[:start]+"""    invoke-static {p0}, LLtWaTalk;->isConversation(Landroid/app/Activity;)Z
    move-result v0
"""+code[end:]+"""
.method static isConversation(Landroid/app/Activity;)Z
    .locals 3
    invoke-virtual {p0}, Ljava/lang/Object;->getClass()Ljava/lang/Class;
    move-result-object v0
    const-string v1, "com.whatsapp.Conversation"
    :again
    if-eqz v0, :no
    invoke-virtual {v0}, Ljava/lang/Class;->getName()Ljava/lang/String;
    move-result-object v2
    invoke-virtual {v1, v2}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v2
    if-nez v2, :yes
    invoke-virtual {v0}, Ljava/lang/Class;->getSuperclass()Ljava/lang/Class;
    move-result-object v0
    goto :again
    :yes
    const/4 v0, 0x1
    return v0
    :no
    const/4 v0, 0x0
    return v0
.end method
""")
