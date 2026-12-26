"""Patch only the verified archive's recording code, before compilar.py runs."""
def install(root):
    from app_fixes import replace_body
    text=root/'smali/LtWaText.smali'
    for signature in ('apply(Landroid/util/DisplayMetrics;F)V','fix(Landroid/content/Context;)V','install()V','watch(Landroid/app/Application;)V'):
        replace_body(text,signature,'    .locals 0\n    return-void')
    text.write_text(text.read_text().replace('SCALE:F = 0.93f','SCALE:F = 1.0f'))
    source=root/'java/src/LtWaOnce.java'
    s=source.read_text()
    def span(begin,end,value):
        nonlocal s
        i=s.index(begin)
        s=s[:i]+value+s[s.index(end,i):]
    span('    private static LtWaOnce badge;', '    private final LtWaTape tape;', '''
    // A panel owns its controls. No process-wide references across chats.
    private final Zone[] zones = new Zone[3];
    private static LtWaOnce badgeFor(RelativeLayout panel) {
        for(int i=0;i<panel.getChildCount();i++){
            View child=panel.getChildAt(i);
            if(child instanceof LtWaOnce)return (LtWaOnce)child;
        }
        return null;
    }

''')
    span('    private static View searched;', '    private static View like(', '''    static View seek(View panel, View found) {
        return found!=null || panel==null ? found : like(panel,0);
    }

''')
    s=s.replace('            if (badge == null', '''            LtWaOnce badge=badgeFor(panel);
            if(badge!=null && badge.tape!=tape){
                for(Zone old:badge.zones)if(old!=null)LtWaTalk.drop(old);
            }
            if (badge == null''').replace('            zone(', '            badge.zone(').replace('private static void zone(', 'private void zone(')
    s=s.replace('        Zone zone = zones[at];','''        Zone zone = zones[at];
        if(key==null){
            if(zone!=null)LtWaTalk.drop(zone);
            zones[at]=null;
            return;
        }''')
    span('            } else if (action == MotionEvent.ACTION_CANCEL','            return true;\n        }\n\n        private int state', '''            }
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL ||
                action==5 || action==6 || !near)held=false;
''')
    span('        private int state(', '        private void fire()', '')
    span('            final int was = state(target);','        }\n    }\n}', '''            if(!target.isAttachedToWindow() || !tape.on)return;
            if(target.hasOnClickListeners())target.performClick();
            else poke(target);
            tape.talk.wake();
''')
    for line in ('        private float fromX;', '        private float fromY;', '                fromX = x;', '                fromY = y;', '        private final boolean firm;', '            this.firm = firm;'):
        s=s.replace(line+'\n','')
    s=s.replace(', boolean firm)',')').replace(', firm);',');').replace('28.0f, true);','28.0f);').replace('9.0f, false);','9.0f);')
    source.write_text(s)
