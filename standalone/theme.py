"""LiquidTab v120 manager theme. Run with the unpacked source directory."""
from pathlib import Path
import hashlib, subprocess, sys, tempfile, zipfile

root=Path(sys.argv[1]).resolve()
base=root/'base/base-sin-classes3.apk'
tool=root/'herramientas/apktool_2.10.0.jar'
assert hashlib.sha256(base.read_bytes()).hexdigest()=='661d5d95fa50c3842a7123fabe66edebf0425e2e4a85cf175a882703b615f70d'
assert hashlib.sha256(tool.read_bytes()).hexdigest()=='c0350abbab5314248dfe2ee0c907def4edd14f6faef1f5d372d3d4abd28f0431'
def run(*args):
    subprocess.run(['java','-Xmx3g','-jar',tool,*args],check=True)

import os,struct,shutil
src=Path(__file__).resolve().parent
sdk=Path(os.environ['ANDROID_HOME'])
jar=sdk/'platforms/android-35/android.jar'
tools=sdk/'build-tools/35.0.0'
def call(*args):
    subprocess.run(args,check=True)
def rename(data):
    b=bytearray(data)
    pos=12
    typ,header,size,count,styles,flags,start,styleStart=struct.unpack_from('<HH6I',b,pos)
    assert typ==1 and flags==256 and not styles and not styleStart
    found=0
    for i in range(count):
        loc=pos+header+4*i
        offset,=struct.unpack_from('<I',b,loc)
        addr=pos+start+offset
        if b[addr:addr+12]==b'\x09\x09LiquidTab\x00':
            struct.pack_into('<I',b,loc,size-start)
            found+=1
    assert found==1
    name=b'Liquid Bar Tabs'
    raw=bytes([len(name)]*2)+name+b'\0'
    raw+=bytes(-len(raw)%4)
    b[pos+size:pos+size]=raw
    struct.pack_into('<I',b,pos+4,size+len(raw))
    struct.pack_into('<I',b,4,len(b))
    return b
with tempfile.TemporaryDirectory() as temp:
    work=Path(temp)
    decoded=work/'decoded'
    run('d','-r','-o',decoded,base)
    main=decoded/'smali/io/github/offlineglass/MainActivity.smali'
    import re
    first=decoded/'smali'
    second=decoded/'smali_classes2'
    labels="""Lock screen|Shortcuts, notifications and media cards|Left shortcut|Right shortcut|Adjust both shortcuts together|Applies to lock screen shortcuts, notifications and media cards.|Liquid glass background|Button diameter|Not installed|Unknown version
Supported version|Other versions may behave differently.|Move down|Move up|Drag to reorder|Default order|Gesture indicator|Auto-hide|When off, the indicator stays visible in apps and hides on Home and Recents.|Auto-hide and window tracking
Follow window|Move the indicator with the app window.|Friends|Groups|Menu|About|Home|Apps|Settings|Support
Contributors|Choose a language for menus and tabs.|Language|Menu language|Chinese|English|Module ready|Module active|Enable in LSPosed|Supported apps
Enabled|Support|Support|Updates|Get updates on Telegram|Telegram|Follow @s23_hype for updates|Created by s23_hype|Updates and support|Open Telegram
Thank you|Thank you|Thanks for your support|Thanks for your support|Meet Freddy|Offline and privacy|Settings and rendering data stay on this device.|Thanks for your support|Telegram|Open channel
Contributors|Curves|Compatibility|Module|Interface|Components|Navigation|Thank you|Thank you|Support
Back|Search apps or packages|Separate shortcut|On|Off|Messages|Contacts|Activity|Bottom tabs|Show in tab bar
Show icon, label and touch target.|Tab disabled|Disabled tabs|Turning this off removes the icon, label and touch target.|This tab is required for the app to work.|Spotify hid this tab based on your account.|Open Zhihu first to load its tabs.|Turn off video ads in Meituan settings first.|Turn off video ads in the app store first.|Separate post button
Move Post to the right|Separate camera button|Place a yellow glass camera button beside four tabs. Its tint follows the bar opacity.|Separate search button|Move search to the right of the tab bar.|Move Create to the right|Show Create as a separate green circle.|Place Post beside four tabs and keep the outer margins. Turn off to restore the original layout.|Four tabs and a translucent blue Post button with separate shadows.|Four tabs and a pink Post button with matching outer margins.
Four tabs and a red Post button with separate shadows.|Four tabs and a clear glass Post button with the original margins.|Glass top bar|Remove feed side margins|Collapse on scroll|Swipe up in the feed to collapse the bar.|Expand Following, Discover and Nearby to the screen edges.|Use a pill bar for four channels and keep the rest unchanged.|Keep the original channels and actions.|Choose pinned pages
Edit pinned pages|Edit bottom tabs|Unpinned|Unpin a page before adding another.|Reading TikTok channels…|Reading Douyin channels…|Fill vertical videos (experimental)|Zoom videos 9:16 or taller to fill the screen. Sides may crop. Reopen the video to apply.|Keep five-tab width with three tabs|Use the same outer margins with three or five tabs.
Separate pinned chat button|Show a green button on the right to collapse pinned chats.|Top and bottom bar transparency|Tab bar transparency|Tab bar transparency factor|Tab bar and mini player transparency|Track color progress|Fill the progress bar with the track color as playback advances.|Auto-hide tab bar|Swipe up to hide and down to restore.
Reset to defaults|Home screen background|No adjustable options|Liquid glass · Prism|Liquid glass · Classic|Glass effects|Glass controls and animation|Liquid glass|Solid mode|Appearance and layout
Background blur · Default 0 dp|Diffusion · Default 100%|Light and dark mix · Default 100%|Glass tint transparency · Default 80%, clear at 100%|Dark mode dimming · Default 100%|Material settings|System default|Restore original layout|Dock blur|Folder blur
Widget blur|Waiting for the launcher to report dock settings.|100% keeps the original system blur.|Horizontal margins|Bottom margin|Security|System settings|Open HyperOS settings|Open Security settings|Floating sidebar glass
Uses the current material, tint and blur.|Home screen zoom|Widget opacity|Widget transparency|App Vault widget transparency|App Vault blur radius|100% keeps the system radius.|Animation|Auto-collapse tab bar|Collapse while scrolling or after a pause in supported apps.
Material|Choose a material for the menu and supported apps.|Solid|No blur|Frosted glass|Use background blur without refraction.|Enable frosted glass|Blur is currently zero. Set it to 4 to enable frosted glass?|Cancel|Confirm
Enable refraction and press animations for bars and sliders.|Use opaque backgrounds for supported controls.|Outline|Adjust the edges of glass controls.|Dynamic color|Use colors from your wallpaper.|Tab bar theme|Match the system or choose light or dark.|System|Light
Dark|Icons only|Hide labels.|Accent selected tab|Use the app accent for the current tab.|Highlight the selected item with the app accent.|HyperOS native blur|Use the system blur renderer.|Backdrop glass|Sample the background with Android graphics.
Capture, blur, refraction and dispersion run locally.|Standard tab bar blur|Refraction and press scaling are off.|Tab width|Bottom spacing|Blur radius|Tint opacity|Icon scale|Text size|Tab bar height
Tab bar height · 50–64 dp|Blur radius · Default 2.0|Tint transparency · Clear at 100% in both themes|Edge highlight strength · Both themes|Highlight transparency · Both themes|Motion effects|Shift refraction and highlights as you tilt your phone.|Viscosity · Lower values bounce more, higher values settle slowly|Horizontal motion · Off at 0%|Vertical motion · Off at 0%
Refraction · Original strength at 100%|Classic navigation buttons|Top gradient blur|Fade the background behind the top bar on supported pages.|Bottom gradient blur|Blur the status bar area on supported pages.|Hide tab labels|Show only icons where tabs have both icons and labels.|Adjust bottom spacing for classic navigation.|Enable refraction and press animations for supported controls.
Disable refraction and press scaling.|Apply changes|Close and reopen the target app after saving.|Reopen the target app after saving. No reboot needed.|Short dramas|Mini games|Sync app store tab settings|Sync with the app store tab manager.|Grant root access|Root access required
Grant Liquid Bar Tabs access in KernelSU or Magisk, then check again.|Root access has not been confirmed.|Could not obtain root access.|Checking…|Later|Check again|Red|Green|Blue|Hide products
Hide store|Hide Home|Hide messages|Hide profile|Forum|Official|Events|Profile|Following|Discover
Post|Member shop|Smart|Products|Store|Exercise|Health|Nearby|Ride|Coupons
Search and explore|Friends|Me|Browse|Cart|Deals|Orders|For you|Video|Mi Home
Devices|Games|Charts|Main|Promotions|Duoduo Video|Price drops|Chat|Account|Search
Notes|Library|Create|Discover music|Starlight|My Taobao|Communities|Shop|WeChat|Contacts
Inbox|Profile|Market|Xianyu|Explore|Services|Tasks|Calendar|Subscriptions|Notifications
You|Hide cloud drive|Hide live streams|Hide Duoduo Video|Hide coupons|Hide search|Hide notes|{0} avatar|Liquid Bar Tabs {0} is ready|{0} · Bottom tabs
Last active in {0}|Recent activity · {0}|{0} (unavailable)|Pinned · Position {0} from right|{0}/3 selected in selection order|{0}/3 selected. Nearby follows your city.|{0}/3 selected. Tabs fill from right to left. Remaining slots follow the current page.|Shortcut glass and diameter|Stack|Long-press menu
Background blur radius|Refraction range|Refraction strength|Super Island and Control Center|Following, Live and For You stay pinned.|Pin in original order|Only on this page|Device center debug · Simulated buttons|Continuous curves|Use continuous edges and outlines when collapsed.
Always show outline|Keep the outline on light backgrounds when collapsed.|Live audio animation|Experimental bars respond to media playback.|Adjust blur and refraction|System material|Use the original system material.|Smooth corners|Turn off to restore system corners.|Notification corner radius
Enable liquid glass to adjust blur and refraction.|Waiting for the system blur limit.|Background zoom|Background color mix|Glass refraction strength|Glass refraction range|Outer margin|Height|Corner radius|Large folder and widget radius
Highlight intensity|Tint strength|Extras|Experimental soft blur from periodic frame samples.|Sample frames periodically for soft blur.|Now Playing status bar background|Blur, tint and wallpaper effects|Current · Liquid glass|Current · Soft glass|Soft glass
Use Xiaomi glass and system corners.|Widget glass|Replace the original widget background.|Classic rose|Use #FA2D48 as the app accent.|iOS tab icons|Heart, running, watch and profile icons.|Simplify profile|Hide membership, habits and fitness sections.|Collapse delay
 seconds|Redesign top bar|Show all channels in the top bar.|Home collapse delay|Redesign Home top bar|Change only For You, Following and the three original shortcuts.|Popup refraction strength|Popup refraction range|Move Xiaotuan to the right|Three tabs on the left and Xiaotuan on the right.
Video stays hidden regardless of Meituan settings.|Page switches|Adjust glass edge highlights.|Simplify tab animation|Slide at normal size with refraction. Turn off to restore zoom. Cold start delay stays the same.|Slider lighting|Turn off to remove slider lighting and shadows.|Submenu blur radius · Lower values keep detail|Wallpaper animation blur · Default 10 dp|Menu tint transparency · Follows theme
Wallpaper dimming|Dock settings|Folders and widgets|Liquid glass material|100% keeps the original height.|Refraction applies to folders and the dock.|Super Island|Media and live audio animation|Control Center|Notifications, controls and volume
Material and curves|Blur and refraction|Restart|Camera|Create|Disable at least one page first.|Enable the glass top bar first.|Enable the redesigned top bar first.|Enable at least one other page.|System UI
Home screen|App Vault|Xiaomi Home|Xiaomi System UI|Simplified Chinese|Open App Vault settings|Open System UI settings|Waiting for the system blur limit.|Applies to the sidebar and video toolbox.|App Vault widgets match the home screen material.
Control Center resources are unavailable on this system.|This size will not fit the grid. Choose a smaller size.|Each stack holds up to seven buttons.|Drag to the center of another button and wait for the outline before releasing.|Edit secondary page|Unstack|Move all controls back to Control Center.|Edit corners|Restore default layout|Reset control positions and sizes to system defaults?
Restart System UI|Mi Home and Xiaomi Interconnect cards will reload. System UI will briefly disappear.|System default 100%|System corners 0 px|Corner radius · Mixed values|Brightness|Volume|Media|Device center|Wi-Fi
Mobile data|Edit|Bluetooth|Flashlight|Location|Hotspot|Auto brightness|Silent|Reading mode|Dark mode
Vibration|Battery saver|Auto-rotate|Stack controls|2 × 2 square|1 × 4 row|Remove from stack|1 × 4 row|2 × 2 square|Screen recording
Mi Share|{0} · Home material and shortcut menu|{0} items|0 turns blur off. System limit {0} px. Release to save.|Background blur · Off at 0, maximum {0} px. Release to save.
""".strip().replace('\n','|').split('|')
    assert len(labels)==475
    labels+=labels[317:327]+labels[471:475]
    table=second/'yp1.smali'
    s=table.read_text()
    keys=re.findall('const-string v1, "(.*)"',s)
    assert len(keys)==len(labels)
    it=iter(labels)
    s,n=re.subn('const-string v2, "(.*)"',lambda m:'const-string v2, "'+next(it)+'"',s)
    assert n==489
    i=s.index('    invoke-virtual {p1}, Ljava/lang/Enum;->ordinal()I',s.index('.method public static a('))
    j=s.index('    :cond_4\n',i)
    s=s[:i]+s[j:]
    table.write_text(s)
    def patch(path,old,new):
        t=path.read_text()
        assert old in t,old
        path.write_text(t.replace(old,new))
    patch(first/'lo1.smali','"Espa\\u00f1ol"','"English"')
    # Always use translated labels, including after loading an older preference.
    f=first/'dj1.smali'
    t=f.read_text()
    i=t.index('    .locals',t.index('.method public static n(Ljava/lang/String;)Llo1;'))
    j=t.index('.end method',i)
    f.write_text(t[:i]+'    .locals 0\n    sget-object p0, Llo1;->h:Llo1;\n    return-object p0\n'+t[j:])
    patch(first/'zd1.smali','Llo1;->g:Llo1;', 'Llo1;->h:Llo1;')
    patch(first/'vq1.smali','"LiquidTab "', '"Liquid Bar Tabs "')
    patch(first/'vq1.smali','0xff1a3825L','0xff123652L')
    patch(first/'vq1.smali','0xffdffae4L','0xffdaf4ffL')
    f=second/'br1.smali'
    t=f.read_text()
    # Keep the status header and the two original action rows in both layouts.
    i=t.index('    packed-switch')
    header=t[t.index('    iget-boolean v0',t.index('    :pswitch_0')):t.index('    .line 204\n')]
    buttons=t[t.index('    new-instance v0, Lht1;',t.index('    const v6, -0x388b1fa8')):t.index('    sget-object p0, Leu1;->K')]
    assert buttons.count('Lpd1;->O')==2 and header.count('Lpd1;->O')==1
    f.write_text(t[:i]+header+buttons+'    return-object v2\n.end method\n')
    f=second/'x61.smali'
    t=f.read_text()
    for key,method in [('h','channel'),('g','credit')]:
        t,n=re.subn(r'    sget-object v0, Lzn1;->'+key+r':Lzn1;[\s\S]*?invoke-interface [^\n]+','    invoke-static {}, Ltabs/Tabs;->'+method+'()V',t)
        assert n==3,(key,n)
    f.write_text(t)
    extras={'fr1':['Continuous curves','Use matching curves on the lock screen, volume slider and Control Center.'],'qq1':['Continuous curves','Use matching curves on the lock screen, volume slider and Control Center.'],'ft1':['Expanded chat menu','Tap + in chat for a list with icons and labels.']*2,'ep1':['None','Collapse pinned chats'],'ct1':['Widget transparency'],'ox1':['Widget transparency'],'a4':['Widget transparency only changes the widget background.'],'g30':['Widget transparency only changes the widget background.'],'az':['Drop onto another button to stack. Drag away to separate.'],'kx':[' controls'],'q73':['Reload requested'],'xx1':[' to sync tabs.','Open '],'w2':['Right resize handle','Left resize handle'],'qx':['Song title','Artist'],'j2':['Xiaomi Home not found','Could not reload Home. Check module scope.'],'u7':['Launcher reloaded. Return to Home.']}
    for name,strings in extras.items():
        f=second/(name+'.smali')
        if not f.exists():f=first/f.name
        t=f.read_text()
        raw=[x for x in re.findall('const-string .+?, "(.*)"',t) if x not in keys and re.search(r'\\u[4-9]',x)]
        assert len(raw)==len(strings),name
        for a,b in zip(raw,strings):t=t.replace('"'+a+'"','"'+b+'"')
        f.write_text(t)
    # Use the original supported adapter registry and installed-package set.
    f=second/'ow0.smali'
    patch(f,'    iget-boolean v5, v8, Ln83;->B:Z','    const/4 v5, 0x0')
    # Leave system group and its detail pages intact.
    assert 'Lcb;->c:Ljava/util/ArrayList;' in f.read_text()
    assert 'LLtThreads;->specs' in next(decoded.glob('smali*/o83.smali')).read_text()
    for package in ('com.whatsapp','com.instagram.barcelona'):
        assert package in (root/'smali/LtThreads.smali').read_text()
    s=main.read_text()
    i=s.index('.method public final onCreate(')
    j=s.index('.end method',i)
    body=s[i:j]
    assert 'Lfl1;' in body and body.count('    return-void')==2
    body=body.replace('    return-void','    invoke-static {p0}, Ltabs/Tabs;->show(Landroid/app/Activity;)V\n    return-void')
    main.write_text(s[:i]+body+s[j:]+"""
.method public dispatchTouchEvent(Landroid/view/MotionEvent;)Z
    .locals 1
    invoke-static {p1}, Ltabs/Tabs;->touch(Landroid/view/MotionEvent;)V
    invoke-super {p0, p1}, Lqr;->dispatchTouchEvent(Landroid/view/MotionEvent;)Z
    move-result v0
    return v0
.end method
""")
    print('Restored Compose manager and translated',len(labels),'labels and templates')
    import glass
    dest=glass.sources(work)
    glass.link(decoded,dest,work)
    # Tint shared surfaces and controls only in the manager process.
    colors={'ff0088ff':'ff00796e','ff0091ff':'ff4de1c1','ff1c1c1e':'ff15232c',
            'fff8f8fa':'fff8fcff','fff2f2f7':'ffeaf0f6','ffe6e6e6':'ffdae5eb'}
    for stem in ('qs0','rs0','yo0','z01'):
        path=first/(stem+'.smali')
        code=path.read_text()
        methods=[]
        for old,new in colors.items():
            if '0x'+old+'L' not in code: continue
            name='tabsColor'+old
            code,n=re.subn(r'(?m)^    const-wide (v\d+), 0x'+old+r'L
    run('b',decoded,'-o',work/'menu.apk')
    with zipfile.ZipFile(work/'menu.apk') as menu:
        dex=menu.read('classes.dex')
        dex2=menu.read('classes2.dex')
        assert b'Meet Freddy' in dex2
        assert b'Ltabs/Tabs;' in dex
    classes=work/'classes'
    classes.mkdir()
    glass.compile_manager(dest,work,classes,sdk)
    call('javac','-encoding','UTF-8','-source','8','-target','8','-cp',str(jar)+os.pathsep+str(classes),'-d',classes,src/'Tabs.java',work/'ManagerLibrary.java')
    call(tools/'d8','--min-api','35','--lib',jar,'--output',work/'ui.zip',*classes.rglob('*.class'))
    with zipfile.ZipFile(work/'ui.zip') as ui: uiDex=ui.read('classes.dex')
    res=work/'res/drawable'
    res.mkdir(parents=True)
    shutil.copy(src/'icon.xml',res/'tabs.xml')
    (work/'AndroidManifest.xml').write_text('<manifest package="tabs.icon" />')
    call(tools/'aapt2','compile','--dir',work/'res','-o',work/'icon.zip')
    call(tools/'aapt2','link','-I',jar,'--manifest',work/'AndroidManifest.xml','--min-sdk-version','35','-o',work/'icon.apk',work/'icon.zip')
    with zipfile.ZipFile(work/'icon.apk') as z: icon=z.read('res/drawable/tabs.xml')
    with zipfile.ZipFile(base) as original, zipfile.ZipFile(work/'patched.apk','w') as out:
        for entry in original.infolist():
            data=original.read(entry)
            if entry.filename=='classes.dex':data=dex
            elif entry.filename=='classes2.dex':data=dex2
            elif entry.filename=='resources.arsc':data=rename(data)
            elif entry.filename=='res/eo.xml':data=icon
            elif entry.filename in ['res/E4.xml','res/av.xml']:
                assert data.count(struct.pack('<I',0x7f050014))==1
                data=data.replace(struct.pack('<I',0x7f050014),struct.pack('<I',0x7f050015))
            out.writestr(entry,data)
        out.writestr('classes4.dex',uiDex,compress_type=zipfile.ZIP_DEFLATED)
        glass.package(out,work,dest)
        out.write(src/'freddy.webp','assets/freddy.webp',compress_type=zipfile.ZIP_STORED)
    base.write_bytes((work/'patched.apk').read_bytes())
,
                lambda match:'    invoke-static {}, L'+stem+';->'+name+'()J\n    move-result-wide '+match[1],code)
            assert n==1
            methods.append(f"""
.method private static {name}()J
    .locals 2
    invoke-static {{}}, Landroid/app/Application;->getProcessName()Ljava/lang/String;
    move-result-object v0
    const-string v1, "io.github.offlineglass"
    invoke-virtual {{v1, v0}}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v0
    if-eqz v0, :original
    const-wide v0, 0x{new}L
    return-wide v0
    :original
    const-wide v0, 0x{old}L
    return-wide v0
.end method
""")
        assert methods
        path.write_text(code+''.join(methods))
    glass.navigation(decoded)
    run('b',decoded,'-o',work/'menu.apk')
    with zipfile.ZipFile(work/'menu.apk') as menu:
        dex=menu.read('classes.dex')
        dex2=menu.read('classes2.dex')
        assert b'Meet Freddy' in dex2
        assert b'Ltabs/Tabs;' in dex
    classes=work/'classes'
    classes.mkdir()
    glass.compile_manager(dest,work,classes,sdk)
    call('javac','-encoding','UTF-8','-source','8','-target','8','-cp',str(jar)+os.pathsep+str(classes),'-d',classes,src/'Tabs.java',work/'ManagerLibrary.java')
    call(tools/'d8','--min-api','35','--lib',jar,'--output',work/'ui.zip',*classes.rglob('*.class'))
    with zipfile.ZipFile(work/'ui.zip') as ui: uiDex=ui.read('classes.dex')
    res=work/'res/drawable'
    res.mkdir(parents=True)
    shutil.copy(src/'icon.xml',res/'tabs.xml')
    (work/'AndroidManifest.xml').write_text('<manifest package="tabs.icon" />')
    call(tools/'aapt2','compile','--dir',work/'res','-o',work/'icon.zip')
    call(tools/'aapt2','link','-I',jar,'--manifest',work/'AndroidManifest.xml','--min-sdk-version','35','-o',work/'icon.apk',work/'icon.zip')
    with zipfile.ZipFile(work/'icon.apk') as z: icon=z.read('res/drawable/tabs.xml')
    with zipfile.ZipFile(base) as original, zipfile.ZipFile(work/'patched.apk','w') as out:
        for entry in original.infolist():
            data=original.read(entry)
            if entry.filename=='classes.dex':data=dex
            elif entry.filename=='classes2.dex':data=dex2
            elif entry.filename=='resources.arsc':data=rename(data)
            elif entry.filename=='res/eo.xml':data=icon
            elif entry.filename in ['res/E4.xml','res/av.xml']:
                assert data.count(struct.pack('<I',0x7f050014))==1
                data=data.replace(struct.pack('<I',0x7f050014),struct.pack('<I',0x7f050015))
            out.writestr(entry,data)
        out.writestr('classes4.dex',uiDex,compress_type=zipfile.ZIP_DEFLATED)
        glass.package(out,work,dest)
        out.write(src/'freddy.webp','assets/freddy.webp',compress_type=zipfile.ZIP_STORED)
    base.write_bytes((work/'patched.apk').read_bytes())
