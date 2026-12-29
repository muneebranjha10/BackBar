class MusicTest {
    static int tests;
    static void check(boolean pass){tests++;if(!pass)throw new AssertionError("test "+tests);}
    public static void main(String[] args){
        for(int d=1;d<=4;d++){
            // Focus with no keyboard, docked keyboard, resized app, IME height changes and close.
            check(MusicGeometry.validWindow(4,360*d,64*d,360*d,800*d,710*d,d,0));
            check(MusicGeometry.validWindow(4,360*d,64*d,360*d,800*d,710*d,d,320*d));
            check(MusicGeometry.validWindow(4,360*d,64*d,360*d,800*d,412*d,d,320*d));
            check(!MusicGeometry.validWindow(4,360*d,64*d,360*d,800*d,15*d,d,320*d));
            check(MusicGeometry.liftForKeyboard(412*d,64*d,480*d,d)==0);
            check(MusicGeometry.liftForKeyboard(710*d,64*d,90*d,d)==0);
            check(!MusicGeometry.searchHost(1,800*d,64*d,d,412*d,480*d));
            check(!MusicGeometry.searchHost(1,64*d,64*d,d,50*d,480*d));
            check(!MusicGeometry.searchHost(1,64*d,64*d,d,710*d,480*d));
            check(MusicGeometry.searchHost(1,64*d,64*d,d,710*d,800*d));
            float base=3*d,current=base,last=0;
            int prior=0;
            for(int inset:new int[]{0,48,160,320,320,320,380,240,100,0,0}){
                int edge=(800-inset)*d;
                int applied=MusicGeometry.ownsOffset(current,last,prior)?prior:0;
                int original=707*d+Math.round(current)+applied;
                check(original==710*d);
                int shift=inset==0?0:MusicGeometry.liftForKeyboard(original,64*d,edge,d);
                current=MusicGeometry.baseTranslation(current,last,prior)-shift;
                last=current;prior=shift;
                check(shift==Math.max(0,(inset-22)*d));
                check(MusicGeometry.searchHost(1,64*d,64*d,d,original-shift,edge));
            }
            check(current==base);
            check(MusicGeometry.baseTranslation(0,-100,100)==0);
            for(int n=0;n<=7;n++){
                boolean valid=n>=3 && n<=5;
                check(MusicGeometry.valid(n,360*d,64*d,360*d,800*d,710*d,d)==valid);
                check(!MusicGeometry.valid(n,360*d,64*d,360*d,800*d,50*d,d));
                check(!MusicGeometry.valid(n,360*d,750*d,360*d,800*d,0,d));
                for(int i=-1;i<=n;i++){
                    check(MusicGeometry.canTap(i,n,n)==(valid && i>=0 && i<n));
                    check(!MusicGeometry.canTap(i,n,n+1));
                    if(valid && i>=0 && i<n)
                        check(Math.abs(MusicGeometry.center(i,80*d,d)-(44+80*i)*d)<.01f);
                }
            }
            check(MusicGeometry.usable(1f,64*d,64*d,d,710*d,774*d,710*d,774*d));
            check(!MusicGeometry.usable(.02f,64*d,64*d,d,710*d,774*d,710*d,774*d));
            check(!MusicGeometry.usable(1f,64*d,12*d,d,710*d,774*d,710*d,722*d));
            check(!MusicGeometry.usable(1f,800*d,64*d,d,710*d,774*d,710*d,774*d));
            check(!MusicGeometry.usable(1f,64*d,64*d,d,710*d,774*d,5*d,69*d));
            check(!MusicGeometry.usable(1f,64*d,64*d,d,710*d,710*d,710*d,774*d));
            check(MusicGeometry.safeHost(62*d,d,710*d,774*d,715*d,777*d));
            check(!MusicGeometry.safeHost(800*d,d,710*d,774*d,0,800*d));
            check(!MusicGeometry.safeHost(54*d,d,710*d,774*d,10*d,64*d));
            check(MusicGeometry.inside(50*d,30*d,120*d,60*d));
            check(!MusicGeometry.inside(0,-1,120*d,60*d));
            check(!MusicGeometry.inside(0,60*d,120*d,60*d));
        }
        System.out.println(tests+" Music slot, touch boundary and geometry checks passed");
    }
}
