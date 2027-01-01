package io.github.muneebranjha10.hypemotion;

import org.junit.Test;
import static org.junit.Assert.*;

public class MotionTest {
    private final Motion m=new Motion();
    private void close(float t) {
        m.close(t,.425f,420,844,738,1602,582.5f,1469.5f,170,170,1,-165,-575);
    }
    @Test public void opensFromActualIcon() {
        m.open(0,582.5f,1469.5f,170,170,472,1024,944,2048,1);
        assertEquals(582.5f,m.x,.01f);assertEquals(1469.5f,m.y,.01f);
        assertEquals(1,m.icon,0);assertEquals(0,m.window,0);
    }
    @Test public void fullCoverage() {
        m.open(.58f,82,1700,130,130,472,1024,944,2048,1);
        assertEquals(944,m.w,.001f);assertEquals(2048,m.h,.001f);
        assertEquals(1,m.window,0);assertEquals(0,m.icon,0);
    }
    @Test public void releaseIsContinuous() {
        close(0);assertEquals(420,m.x,.01f);assertEquals(844,m.y,.01f);
        assertEquals(738,m.w,.01f);assertEquals(1602,m.h,.01f);
        close(.035f);assertTrue(m.y<844);
    }
    @Test public void bounceAndSettle(){
        close(.425f);assertEquals(167,m.w,.02f);assertEquals(177,m.h,.02f);
        close(.47f);assertTrue(m.y>1469.5f);assertTrue(m.w>170);
        close(.76f);assertEquals(582.5f,m.x,.01f);assertEquals(1469.5f,m.y,.01f);
        assertEquals(170,m.w,.01f);assertEquals(170,m.h,.01f);assertEquals(0,m.window,0);
    }
    @Test public void rejectsWrongGeometry(){
        assertFalse(Motion.supported(2048,944,170,170,2048,944));
        assertFalse(Motion.supported(944,2048,680,360,944,2048));
        assertFalse(Motion.supported(944,2048,Float.NaN,170,944,2048));
        assertTrue(Motion.supported(944,2048,170,170,738,1602));
    }
    @Test public void screenAndRateSweep(){
        for(int fps:new int[]{60,90,120,144})for(int width:new int[]{720,944,1080,1440}){
            float u=width/944f;
            for(int x:new int[]{92,363,582,850})for(int y:new int[]{109,718,968,1469,1900}){
                for(int i=0;i<fps;i++){
                    float t=i/(float)fps;
                    m.open(t,x*u,y*u,170*u,170*u,472*u,1024*u,width,2048*u,u);
                    assertTrue(m.valid(width,2048*u));
                    m.close(t,.425f,420*u,844*u,738*u,1602*u,x*u,y*u,170*u,170*u,u,-165*u,-575*u);
                    assertTrue(m.valid(width,2048*u));
                    assertTrue(m.w>142*u && m.h>140*u);
                }
            }
        }
    }
}
