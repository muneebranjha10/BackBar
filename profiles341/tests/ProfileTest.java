package tabs;

import java.util.Arrays;

public final class ProfileTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    private static void roundTrip(Tuning t) {
        Tuning copy = Tuning.from(t.encode());
        check(copy.encode().equals(t.encode()) && copy.mode==t.mode && copy.auto==t.auto);
        for (int j=0; j<4; j++) check(copy.value(j)==t.value(j));
    }
    public static void main(String[] args) {
        String[] names = {"Ultra (High-end)","Balanced","Midrange","Performance","Low-end","Potato"};
        String[] encoded = {"0,100,100,100,100,", "1,70,65,115,55,", "2,45,45,125,30,",
                            "2,30,30,135,20,", "2,12,15,150,5,", "3,0,0,150,0,"};
        check(Arrays.equals(names, Tuning.modes()));
        Tuning.modes()[0]="changed";
        check(Arrays.equals(names, Tuning.modes()));
        Tuning defaults=Tuning.defaults();
        check(defaults.encode().equals(encoded[0]+"0"));
        for (String bad : new String[]{null,"","4,80,40,120,0,1","2,1,1,1,1,0","2,3,no,100,1,0"})
            check(Tuning.from(bad).encode().equals(defaults.encode()));
        for (int i=0; i<names.length; i++) {
            for (boolean auto : new boolean[]{true,false}) {
                Tuning t=defaults.saver(auto).choose(i);
                check(t.mode==i && t.auto==auto && t.encode().equals(encoded[i]+(auto?"1":"0")));
                roundTrip(t);
                roundTrip(t.saver(!auto));
                check(t.saver(!auto).mode==i && t.saver(!auto).auto!=auto);
                check(t.choose(-1)==t && t.choose(names.length)==t);
                for (int j=0; j<4; j++) {
                    int old=t.value(j);
                    check(t.adjust(j,old)==t && t.adjust(j,Float.NaN)==t);
                    check(t.adjust(j,-20).value(j)==(j==2?50:0));
                    check(t.adjust(j,240).value(j)==(j==2?200:100));
                    Tuning custom=t.adjust(j,68.6f);
                    check(custom.value(j)==69 && t.value(j)==old);
                    roundTrip(custom);
                    check(custom.choose(i).encode().equals(t.encode()));
                    check(custom.adjust(j,old).mode==i);
                }
                for (int k=0; k<names.length; k++)
                    check(t.choose(k).encode().equals(encoded[k]+(auto?"1":"0")));
            }
        }
        for (int i=0; i<4; i++) {
            String old = i+",22,34,98,19,1";
            check(Tuning.from(old).encode().equals(old));
        }
        System.out.println("Checked 6 presets, all switches, slider limits, saver, invalid data and legacy profiles.");
    }
}
