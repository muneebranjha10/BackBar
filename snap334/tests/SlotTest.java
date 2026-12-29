public final class SlotTest {
    static void ok(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        int checks = 0;
        for (int w : new int[]{540,720,759,945,1080,1440}) {
            for (float dp : new float[]{1,1.5f,2,2.5f,3,4}) {
                for (int n=3; n<=6; n++) {
                    float slot=(w-8*dp)/n;
                    for (int pos=0;pos<n;pos++) {
                        float x=SlotMetrics.center(pos,slot,dp);
                        ok(Math.abs(x + SlotMetrics.center(n-1-pos,slot,dp) - w) < .001f);
                        ok((int)((x-4*dp)/slot)==pos);
                        for (float label : new float[]{0,.5f,1}) {
                            for (float scale : new float[]{.6f,1,1.7f}) {
                                float size=SlotMetrics.size(26*dp,scale,slot,58*dp,label);
                                ok(size > 0 && size <= slot*.69f && size <= 58*dp*.65f);
                                ok(x-size/2>0 && x+size/2<w);
                                checks++;
                            }
                        }
                    }
                }
            }
        }
        float slot=(759-8*2.5f)/5;
        ok(Math.abs(SlotMetrics.center(1,slot,2.5f)+93-324.7f)<.01f);
        ok(Math.abs(SlotMetrics.center(2,slot,2.5f)+93-472.5f)<.01f);
        for (String v : new String[]{"24","1","9+","99+","999+","٢٤"}) ok(SlotMetrics.countText(v));
        for (String v : new String[]{"Chat","0","",null,"4m","+","1234","1+1"}) ok(!SlotMetrics.countText(v));
        for (int i=0; i<5; i++) {
            ok(SlotMetrics.kind(0,i,5)==i+1);
            ok(SlotMetrics.kind(5-i,i,5)==5-i);
        }
        ok(SlotMetrics.kind(0,3,4)==0 && SlotMetrics.kind(0,4,6)==0);
        System.out.println("Passed " + checks + " layout cases plus badge and order checks");
    }
}
