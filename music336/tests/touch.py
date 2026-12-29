"""Reject touch interception, extra views or replacing click targets in the Music DEX."""
import re,subprocess,sys,zipfile,tempfile
from pathlib import Path
with tempfile.TemporaryDirectory() as d, zipfile.ZipFile(sys.argv[1]) as z:
 p=Path(d)/'classes9.dex'
 p.write_bytes(z.read(p.name))
 code=subprocess.check_output(['dexdump','-d',p],text=True)
 for name in ('dispatchTouchEvent','performClick','dispatchGenericMotionEvent','setOnTouchListener','setOnClickListener','addView','setClickable','setFocusable','setVisibility','setEnabled','requestFocus','clearFocus','setTouchDelegate','setOnKeyListener','setOnFocusChangeListener','setWindowCallback','setPadding','setLayoutParams','setTranslationY','setTranslationX','getOverlay'):
    assert not re.search(r';\.'+name+r':',code),name
 for item in ['Landroid/view/MotionEvent;', 'Landroid/view/Window;', 'Landroid/view/WindowManager;', 'GlassHostLayout;', 'Landroid/widget/EditText;', 'NavigationCandidate;.<init>','Landroid/view/View;.setAlpha:', 'Landroid/view/ViewGroup;.setAlpha:']:
    assert item not in code,item
 assert 'pivot_bar' in code and 'setBackground:' in code
 assert 'Landroid/graphics/drawable/Drawable;' in code
 print('PASS: Music patch has no motion events, overlay installation, click forwarding, focus changes or navigation candidate creation')
