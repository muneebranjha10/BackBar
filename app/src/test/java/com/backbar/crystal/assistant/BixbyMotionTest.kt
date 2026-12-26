package com.backbar.crystal.assistant

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.xposed.systemui.PinMaterialPolicy
import org.junit.Assert.*
import org.junit.Test

class BixbyMotionTest {
    @Test fun answerToSearchKeepsCornersAndStaysOpen() {
        val m = BixbyMotion()
        m.show(Stage.ANSWER,0)
        val card = m.sample(1100)
        m.show(Stage.TYPING,1100)
        assertEquals(card,m.sample(1100))
        assertEquals(BixbyMotion.search,m.sample(1500))
        m.show(Stage.TYPING,2600)
        assertEquals(BixbyMotion.search,m.sample(4000))
    }

    @Test fun searchWidensBeforeTheFieldSettles() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,0)
        m.show(Stage.TYPING,1000)
        assertTrue(m.sample(1080).w in .54f.. .66f)
        assertEquals(0f,m.fieldReveal(1080),0f)
        assertTrue(m.sample(1160).w in .79f.. .89f)
        assertTrue(m.sample(1160).h > m.sample(1280).h)
        assertEquals(1f,m.fieldReveal(1250),0f)
        assertEquals(.258f,m.sample(1360).h,.001f)
    }

    @Test fun typingAndStatusKeepContinuity() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,0)
        val f = m.sample(1100)
        m.show(Stage.TYPING,1100)
        assertEquals(f,m.sample(1100))
        assertTrue(m.sample(1260).w > .70f)
        assertEquals(.94f,m.sample(1100+BixbyMotion.TYPE_MS).w,0f)
        m.show(Stage.THINKING,1600)
        assertEquals(.632f,m.sample(2400).w,0f)
        assertTrue(m.sample(2600).w in .64f.. .93f)
        val expanded = m.sample(3000)
        assertEquals(.94f,expanded.w,.001f)
        m.show(Stage.ANSWER,3000)
        assertEquals(expanded,m.sample(3000))
    }

    @Test fun glintTravelsClockwiseAndFreezesOnDismissal() {
        val m = BixbyMotion()
        m.show(Stage.THINKING,100)
        for (i in 0..5) {
            val phase = m.dotPhase(100L + (1000L*i+3)/6)
            assertTrue(Spinner.brightness(i*1.0471976f,phase) > .999f)
            assertTrue(Spinner.brightness(i*1.0471976f+3.141593f,phase) < .001f)
        }
        val before = m.dotPhase(864)
        m.show(Stage.ANSWER,864)
        assertEquals(before,m.dotPhase(915),0f)
    }

    @Test fun negativeDbMeterRespondsToSpeechAboveNoiseFloor() {
        val light = SpeechLight()
        light.offer(-62f,10)
        assertEquals(0f,light.amplitude(20),0f)
        light.offer(-60f,30)
        assertEquals(0f,light.amplitude(40),0f)
        light.offer(-30f,60)
        assertTrue(light.amplitude(102) > .8f)
        assertEquals(0f,light.amplitude(1200),0f)
    }

    @Test fun dbFallbackRespectsVendorAndSilence() {
        val light = SpeechLight()
        light.offerDb(-2f,0)
        light.offerDb(Float.NaN,1)
        assertEquals(0f,light.amplitude(5),0f)
        light.offerDb(11f,10)
        assertTrue(light.amplitude(42) > .6f)
        assertTrue(light.onset() > .9f)
        light.offer(0f,50)
        light.offerDb(12f,51)
        assertTrue(light.amplitude(150) < .3f)
        light.offerDb(11f,310)
        assertTrue(light.amplitude(340) > .9f)
        assertEquals(0f,light.amplitude(1500),0f)
    }

    @Test fun capsuleStaysNearCutoutAndUnfoldsDownwards() {
        val motion = BixbyMotion()
        motion.show(Stage.LISTENING,0)
        var last = motion.sample(0)
        for (now in 8L..320L step 8) {
            val f = motion.sample(now)
            assertTrue(f.w >= last.w && f.h >= last.h && f.top <= last.top)
            assertTrue(f.top+f.h >= last.top+last.h)
            last = f
        }
        assertEquals(.382f,last.w,.005f)
        assertEquals(.312f,last.h,.013f)
        motion.show(Stage.THINKING,330)
        assertEquals(0f,motion.sample(370).dots,0f)
        assertTrue(motion.sample(480).w > .54f)
    }
    @Test fun noSpeechMeansNoRainbowEvenAfterLongSilence() {
        val light = SpeechLight()
        for (now in 0L..9000L step 8) assertEquals(0f,light.amplitude(now),0f)
        for (v in listOf(Float.NaN,Float.POSITIVE_INFINITY,-30f,0f)) light.offer(v,9001L)
        assertEquals(0f,light.amplitude(9010L),0f)
    }
    @Test fun syllablesAttackQuicklyAndMissingSamplesFade() {
        val light = SpeechLight()
        light.amplitude(0L)
        light.offer(60f,1L)
        val first = light.amplitude(9L)
        assertTrue(first in .15f.. .35f)
        assertTrue(light.amplitude(85L) > .9f)
        assertTrue(light.amplitude(186L) in .25f.. .5f)
        assertEquals(0f,light.amplitude(1086L),0f)
        light.offer(30f,1090L)
        assertTrue(light.amplitude(1130L) > .4f)
    }
    @Test fun speechSmoothingIsIndependentOfRefreshRate() {
        fun sample(period: Long): Float {
            val light = SpeechLight()
            light.amplitude(0L)
            light.offer(20f,0L)
            for (now in period..96L step period) light.amplitude(now)
            return light.amplitude(96L)
        }
        assertEquals(sample(8L),sample(16L),.0001f)
        assertEquals(sample(8L),sample(32L),.0001f)
    }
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
    @Test fun processingRetargetsWithoutJumpingAndDoesNotRestartOnRepeatedSamples() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,0)
        val before = m.sample(1400)
        m.show(Stage.THINKING,1400)
        assertEquals(before,m.sample(1400))
        m.show(Stage.THINKING,1580)
        val pill = m.sample(1760)
        assertEquals(.632f,pill.w,0f)
        assertEquals(.156f,pill.h,0f)
        assertEquals(1f,pill.dots,0f)
        assertEquals(0f,pill.wave,0f)
        m.show(Stage.ANSWER,1910)
        assertEquals(pill,m.sample(1910))
        assertTrue(m.sample(2010).dots in .01f.. .99f)
        assertEquals(0f,m.sample(2210).dots,0f)
    }
    @Test fun geometryAndCancel() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,0)
        assertEquals(.356f,m.sample(0).w,0f)
        assertTrue(m.sample(216).h in .26f.. .29f)
        val before = m.sample(300)
        m.show(Stage.LISTENING,300)
        assertEquals(before,m.sample(300))
        assertTrue(m.sample(490).h in .305f.. .318f)
        assertTrue(m.moving(719))
        assertFalse(m.moving(720))
        assertEquals(.382f,m.sample(1152).w,.003f)
        assertEquals(.312f,m.sample(1152).h,.004f)
        assertEquals(1f,m.sample(1152).wave,0f)
        m.show(Stage.ANSWER,1210)
        assertTrue(m.moving(1509))
        assertFalse(m.moving(1510))
        assertEquals(.94f,m.sample(1510).w,0f)
        assertEquals(.52f,m.sample(1510).h,0f)
        m.show(Stage.CLOSED,1515)
        assertTrue(m.sample(1690).opacity>.99f)
        assertEquals(0f,m.sample(1515+BixbyMotion.MAX_CLOSE).opacity,0f)
    }
    @Test fun slowerReleaseKeepsDropShapeWhenWindowDetaches() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,100)
        val start = 3090L
        val before = m.sample(start)
        m.show(Stage.CLOSED,start)
        assertEquals(before,m.sample(start))
        val tip = m.sample(start+371)
        assertTrue(tip.h > tip.w && tip.w in .13f.. .18f)
        assertTrue(m.sample(start+555).w < .034f)
        m.show(Stage.CLOSED,start+560)
        assertEquals(.4f,m.closing(start+560),.0001f)
        assertTrue(m.moving(start+664))
        assertFalse(m.moving(start+665))
        assertEquals(0f,m.sample(start+665).opacity,0f)
    }
    @Test fun landscapeKeepsTheOrbAndFitsWideAnswers() {
        val m = BixbyMotion()
        m.show(Stage.LISTENING,10)
        for ((w,h) in listOf(1080 to 2340,2340 to 1080,2160 to 1080,1080 to 1080)) {
            val unit = BixbyMotion.unit(w,h)
            assertEquals(1080,unit)
            for (at in 10L..3100L step 8) {
                val v = m.sample(at)
                assertTrue(v.w*unit <= w && (v.top+v.h)*unit <= h)
                assertTrue(v.top >= .0089f && v.r*2<=minOf(v.w,v.h)+.0001f)
            }
            val area = (w*.90f).toInt()
            val width = BixbyMotion.panelWidth(w,h,area)*unit
            assertTrue(width in area.toFloat()..w.toFloat())
        }
        m.show(Stage.LISTENING,3200,animate=false)
        assertEquals(BixbyMotion.lens,m.sample(3200))
        m.show(Stage.CLOSED,3201,animate=false)
        assertEquals(0f,m.sample(3201).opacity,0f)
    }
    @Test fun wideParagraphRetainsTheSameRowMetrics() {
        val w = 548
        val pixels = IntArray(w*125) { 0xff01104e.toInt() }
        fun mark(x: Int,y: Int,width: Int) {
            repeat(12) { pixels.fill(-1,(y+it)*w+x,(y+it)*w+x+width) }
        }
        mark(16,24,388)
        for (x in listOf(417,440,461,485,507)) mark(x,54,10)
        assertEquals(ReplyRows.Bounds(24,36),ReplyRows.find(pixels,125,w))
        mark(25,84,66)
        assertNull(ReplyRows.find(pixels,125,w))
    }
    @Test fun noJumpOnInterruptionOrSpam() {
        val m = BixbyMotion()
        for (i in 0..400) {
            val t = 70L*i
            val v = m.sample(t)
            m.show(Stage.entries[(i+1)%Stage.entries.size],t)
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
    @Test fun emptyResponseCannotRevealTheNativeLoadingPlate() {
        val route = BixbyStages()
        route.update("PROCESSING","Loading",true,0L)
        assertEquals(Stage.THINKING,route.update("RESPONDING","Empty",true,620L))
        assertEquals(Stage.THINKING,route.update("RESPONDING","Empty",true,960L))
        assertEquals(Stage.THINKING,route.update("STREAMING","Streaming",false,1000L))
        assertEquals(Stage.THINKING,route.update("STREAMING","Streaming",true,1020L))
        assertEquals(Stage.ANSWER,route.update("STREAMING","Streaming",true,1100L))
        assertEquals(Stage.ANSWER,route.update("IDLE","Completed",true,1120L))
    }
    @Test fun followsAssistantAndWaitsForRealAnswer() {
        val r = BixbyStages()
        assertEquals(Stage.LISTENING,r.update("LISTENING","Completed",true,0))
        assertEquals(Stage.LISTENING,r.update("STREAMING","Empty",false,500))
        assertEquals(Stage.THINKING,r.update("PROCESSING","Loading",false,1800))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Streaming",true,1900))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Completed",false,2200))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Completed",true,2300))
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Completed",true,2380))
        assertEquals(Stage.ANSWER,r.update("IDLE","Completed",true,2450))
        assertEquals(Stage.LISTENING,r.update("LISTENING","Completed",true,2750))
    }
    @Test fun silenceAndShortLoadingFramesNeverOpenAReply() {
        val r = BixbyStages()
        for (time in listOf(0L,1200L,4500L,9000L))
            assertEquals(Stage.LISTENING,r.update("IDLE","Empty",false,time))
        r.update("PROCESSING","Loading",false,9200)
        assertEquals(Stage.THINKING,r.update("RESPONDING","Loading",true,9350))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Loading",true,9830))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Streaming",true,9900))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Loading",false,9940))
        assertEquals(Stage.THINKING,r.update("RESPONDING","Streaming",true,9990))
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Streaming",true,10080))
    }
    @Test fun materialRequiresCompleteNativePhonePad() {
        for (n in 0..12) for (panel in listOf(true,false))
            for (portrait in listOf(true,false)) for (labels in listOf(true,false)) {
                assertEquals(panel && portrait && labels && n==10,
                    PinMaterialPolicy.canDecorate(panel,portrait,n,labels))
            }
    }

    @Test fun oversizedRepliesHaveReachableEndsInBothOrientations() {
        for (unit in listOf(360,720,1080,1440)) for (available in listOf(unit*2,unit*4/5,unit*2/3)) {
            val cap = ReplyViewport.limit(unit,available)
            for (height in listOf(1,unit/3,unit,unit*2,unit*100,1_000_000)) {
                val card = minOf(cap,BixbyMotion.answerHeight(unit,height))
                assertTrue(card in .29f..1.12f)
                assertTrue(card*unit <= available+.01f)
                val viewport = ReplyViewport.extent(unit,card,height)
                assertTrue(viewport in 1..height)
                assertTrue(viewport + .162f*unit <= card*unit+.51f)
                assertEquals(0,ReplyViewport.offset(-1,height,viewport))
                assertEquals(height,ReplyViewport.offset(Int.MAX_VALUE,height,viewport)+viewport)
                val foreground = BixbyMotion()
                foreground.show(Stage.ANSWER,0L,card)
                assertEquals(card,foreground.sample(500).h,0f)
            }
        }
    }

    @Test fun growingReplyKeepsReadingPositionAndClampsOnShrink() {
        val extent = ReplyViewport.extent(1080,1.10f,3200)
        val reading = 1380
        for (h in 3200..10000 step 17)
            assertEquals(reading,ReplyViewport.offset(reading,h,extent))
        assertEquals(40,ReplyViewport.offset(reading,extent+40,extent))
        assertEquals(0,ReplyViewport.offset(reading,200,extent))
    }

    @Test fun streamingPastLoadingBudgetStaysInAnswer() {
        val stages = BixbyStages()
        stages.update("PROCESSING","Loading",true,0L)
        stages.update("RESPONDING","Streaming",true,16000L)
        for (t in 16100L..180000L step 85L) {
            assertEquals(Stage.ANSWER,stages.update("RESPONDING","Streaming",true,t))
            assertFalse(stages.timedOut(t))
        }
        assertEquals(Stage.ANSWER,stages.update("IDLE","Completed",true,200000L))
        assertEquals(Stage.LISTENING,stages.update("LISTENING","Empty",false,200020L))
    }
}
