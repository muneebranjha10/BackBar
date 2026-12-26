package com.backbar.crystal.center;
import org.junit.Test;
import static org.junit.Assert.*;

public class CenterPolicyTest {
    @Test public void endpointsAndFlicks() {
        assertFalse(CenterPolicy.open(false,.3f,0,false));
        assertTrue(CenterPolicy.open(false,.31f,0,false));
        assertTrue(CenterPolicy.open(false,.01f,601,false));
        assertFalse(CenterPolicy.open(true,.99f,-601,false));
        assertTrue(CenterPolicy.open(true,.75f,0,false));
        assertFalse(CenterPolicy.open(true,.74f,0,false));
    }
    @Test public void cancellationKeepsPriorState() {
        assertFalse(CenterPolicy.open(false,1,900,true));
        assertTrue(CenterPolicy.open(true,0,-900,true));
        assertFalse(CenterPolicy.open(false,Float.NaN,900,false));
    }
    @Test public void scopeAndLock() {
        for(int mask=0;mask<32;mask++) {
            assertEquals(mask==31, CenterPolicy.eligible((mask&1)!=0,(mask&2)==0,(mask&4)!=0,(mask&8)!=0,(mask&16)!=0));
        }
    }
    @Test public void eachDismissalReplaysOnce() {
        CenterPolicy.Reveal reveal = new CenterPolicy.Reveal();
        for (int i=0;i<50;i++) {
            reveal.opened();
            reveal.opened(); // an interrupted close settled back open
            assertTrue(reveal.dismiss());
            assertFalse(reveal.dismiss());
        }
    }
    @Test public void incompletePullDoesNotRevealHome() {
        assertFalse(new CenterPolicy.Reveal().dismiss());
    }
    @Test public void cornersMeetBothEdgesWithoutJumping() {
        float last = 0;
        for(int y=0; y<=2400; y++) {
            float r=CenterPolicy.corners(y,2400,3);
            assertTrue(r>=0 && r<=126.001f);
            assertTrue(Math.abs(last-r)<1.01f);
            if(y==0 || y==2400) assertEquals(0f,r,0f);
            last=r;
        }
    }
    @Test public void motionBounds() {
        assertEquals(420L,CenterPolicy.duration(50,0));
        assertEquals(180L,CenterPolicy.duration(100,9000));
        assertEquals(620L,CenterPolicy.duration(-1,Float.NaN));
    }
}
