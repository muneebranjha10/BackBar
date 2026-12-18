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
        assertEquals(.5f,BixbyMotion.replyOpacity(200),.001f)
        assertEquals(1f,BixbyMotion.replyOpacity(255),0f)
        val card = motion.sample(555)
        assertEquals(1f,card.opacity,0f)
        assertEquals(1f,card.card,0f)
        assertTrue((BixbyMotion.TOP + card.h - .032f)*945 > 105 + 489)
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
        assertEquals(.60f,m.sample(500).w,0f)
        assertEquals(1f,m.sample(500).dots,0f)
        m.show(Stage.ANSWER,505)
        assertEquals(.94f,m.sample(750).w,0f)
        assertEquals(.52f,m.sample(750).h,0f)
        m.show(Stage.CLOSED,785)
        assertEquals(0f,m.sample(960).opacity,0f)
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
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Completed",true,2300))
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
