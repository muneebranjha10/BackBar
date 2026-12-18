package com.backbar.crystal.assistant

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.xposed.systemui.PinMaterialPolicy
import org.junit.Assert.*
import org.junit.Test

class BixbyMotionTest {
    @Test fun glassStaysVisibleAsRealReplyAppears() {
        val motion = BixbyMotion()
        motion.show(Stage.THINKING,0)
        val height = BixbyMotion.answerHeight(945,489)
        motion.show(Stage.ANSWER,300,height)
        assertEquals(0f,BixbyMotion.replyOpacity(100),0f)
        assertEquals(.5f,BixbyMotion.replyOpacity(275),.001f)
        assertEquals(1f,BixbyMotion.replyOpacity(385),0f)
        val card = motion.sample(685)
        assertEquals(1f,card.opacity,0f)
        assertEquals(1f,card.card,0f)
        assertTrue((BixbyMotion.TOP + card.h - .032f)*945 > 105 + 489)
    }
    @Test fun collapsesOnlyRecognizedFeedbackFooter() {
        // Geometry of the two-line reply in the S23 report, reduced to simple strokes.
        val w = ReplyRows.WIDTH
        val pixels = IntArray(w*153) { 0xff01104e.toInt() }
        fun mark(x: Int, y: Int, width: Int, height: Int) {
            repeat(height) { pixels.fill(-1,(y+it)*w+x,(y+it)*w+x+width) }
        }
        assertNull(ReplyRows.find(pixels,153))
        mark(14,24,230,12)
        mark(14,42,162,13)
        // Unrecognized layouts must keep their visible controls.
        assertNull(ReplyRows.find(pixels,153))
        for (x in listOf(161,184,205,229)) mark(x,71,10,12)
        assertNull(ReplyRows.find(pixels,153))
        mark(251,71,9,12)
        mark(268,140,2,1) // A stray pixel pair at the old rounded border.
        val rows = requireNotNull(ReplyRows.find(pixels,153))
        assertEquals(24,rows.top)
        assertEquals(55,rows.bottom)
        val small = BixbyMotion.compactHeight(945,(rows.bottom-rows.top)*895f/w)
        assertTrue(small in .29f..0.32f)
        assertTrue(small < BixbyMotion.answerHeight(945,489)*.5f)
        mark(11,96,222,23)
        assertNull(ReplyRows.find(pixels,153))
    }

    @Test fun referenceSizedParagraphHasRoomForClearFoot() {
        val h = BixbyMotion.compactHeight(1080,390f)
        assertTrue(h in .51f..0.54f)
        assertTrue(h - BixbyMotion.TEXT_TOP - 390f*BixbyMotion.TEXT_SCALE/1080f > .11f)
        val m = BixbyMotion()
        m.show(Stage.THINKING,0)
        m.show(Stage.ANSWER,520,h)
        for (elapsed in 0L..400L) {
            val ink = BixbyMotion.replyOpacity(elapsed)
            if (ink > 0f) assertTrue(m.sample(520L+elapsed).w > .88f)
        }
    }

    @Test fun optInAndSynced() {
        assertFalse(GlassPrefMapper.default(GlassToggle.BIXBY_GLASS))
        assertEquals(PrefKeys.BIXBY_GLASS, GlassPrefMapper.key(GlassToggle.BIXBY_GLASS))
        assertTrue(PrefKeys.BIXBY_GLASS in SyncedPrefKeys.all)
    }
    @Test fun geometryAndCancel() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,0)
        assertEquals(.3f,m.sample(0).w,0f)
        assertEquals(BixbyMotion.lens,m.sample(260))
        m.show(Stage.THINKING,300)
        assertTrue(m.moving(524))
        assertFalse(m.moving(525))
        assertEquals(.60f,m.sample(525).w,0f)
        assertEquals(1f,m.sample(525).dots,0f)
        m.show(Stage.ANSWER,810)
        assertTrue(m.moving(1109))
        assertFalse(m.moving(1110))
        assertEquals(.94f,m.sample(1110).w,0f)
        assertEquals(.52f,m.sample(1110).h,0f)
        m.show(Stage.CLOSED,1115)
        assertEquals(0f,m.sample(1290).opacity,0f)
    }
    @Test fun noJumpOnInterruptionOrSpam() {
        val m = BixbyMotion()
        for (i in 0..400) {
            val t = 70L*i
            val v = m.sample(t)
            m.show(Stage.entries[(i+1)%4],t)
            assertEquals(v,m.sample(t))
            assertTrue(v.h >= v.r*2-.0001f)
            assertTrue(v.wave in 0f..1f && v.opacity in 0f..1f)
        }
    }
    @Test fun reducedMotionAndLongCards() {
        val m = BixbyMotion()
        m.show(Stage.ANSWER,200,4.2f,false)
        assertFalse(m.moving(200))
        assertEquals(1.12f,m.sample(200).h,0f)
    }
    @Test fun followsAssistantAndWaitsForRealAnswer() {
        val r = BixbyStages()
        assertEquals(Stage.LISTENING,r.update("LISTENING","Completed",true,0))
        assertEquals(Stage.LISTENING,r.update("STREAMING","Empty",false,500))
        assertEquals(Stage.THINKING,r.update("PROCESSING","Loading",false,1800))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Streaming",true,1900))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Completed",false,2200))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Completed",true,2300))
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Completed",true,2310))
        assertEquals(Stage.ANSWER,r.update("IDLE","Completed",true,2450))
        assertEquals(Stage.LISTENING,r.update("LISTENING","Completed",true,2750))
    }
    @Test fun materialRequiresCompleteNativePhonePad() {
        for (n in 0..12) for (panel in listOf(true,false))
            for (portrait in listOf(true,false)) for (labels in listOf(true,false)) {
                assertEquals(panel && portrait && labels && n==10,
                    PinMaterialPolicy.canDecorate(panel,portrait,n,labels))
            }
    }
}
