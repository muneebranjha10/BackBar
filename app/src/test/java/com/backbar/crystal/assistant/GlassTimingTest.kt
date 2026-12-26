package com.backbar.crystal.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTimingTest {
    @Test fun constrainedPhonesKeepRefractionAtReducedCadence() {
        val high = 8L shl 30
        assertTrue(GlassTiming.economical(false,8,4L shl 30,false))
        assertTrue(GlassTiming.economical(false,8,high,true))
        assertTrue(GlassTiming.economical(true,8,high,false))
        assertTrue(GlassTiming.economical(false,4,high,false))
        assertTrue(!GlassTiming.economical(false,8,high,false))
        assertEquals(30f,GlassTiming.frameRate(true),0f)
    }

    @Test fun firstInvocationWaitsForViewsAndRefreshesTheHomeBinding() {
        assertTrue(GlassTiming.retryStartup(0L))
        assertTrue(GlassTiming.retryStartup(850L))
        assertTrue(!GlassTiming.retryStartup(1600L))
        assertEquals(110L,GlassTiming.leaseInterval(120L))
        assertEquals(280L,GlassTiming.leaseInterval(500L))
        assertEquals(1200L,GlassTiming.leaseInterval(800L))
    }
    @Test fun framesFollowDisplayTimeInsteadOfFixedSixtyHzSteps() {
        assertEquals(120f,GlassTiming.TARGET_HZ,0f)
        val animation = BixbyMotion()
        animation.show(Stage.LISTENING,100L)
        val phases = (0 until 120).map {
            val t = 1000L + it*1000L/120L
            val shell = GlassTiming.frameTime(t,t+2L)
            val lens = GlassTiming.frameTime(t,t+6L)
            assertEquals(shell,lens)
            animation.time(shell)
        }
        assertEquals(120,phases.distinct().size)
        assertEquals(2030L,GlassTiming.frameTime(0L,2030L))
        assertEquals(2030L,GlassTiming.frameTime(1710L,2030L))
    }

    @Test fun opticalRegionContainsOpeningAndClosingInBothOrientations() {
        for ((w,h) in listOf(1080 to 2340,2340 to 1080)) {
            val m = BixbyMotion()
            m.show(Stage.LISTENING,0L)
            val u = BixbyMotion.unit(w,h)
            for (step in 0..224) {
                val t = step*1000L/120L
                if (step == 120) m.show(Stage.CLOSED,t)
                val f = m.sample(t)
                val width = GlassTiming.width(u,w,f.w)
                val height = GlassTiming.height(u,h,0,f.h)
                val left = GlassTiming.left(w*.5f,width,w)
                assertTrue(left >= 0 && left+width <= w)
                assertTrue(width >= f.w*u && height >= (f.top+f.h)*u)
                assertTrue(width*height < w*h*.20)
            }
        }
    }

    @Test fun answerCropNeverExceedsWindow() {
        assertEquals(1080,GlassTiming.width(1080,1080,.94f))
        assertEquals(1080,GlassTiming.height(1080,1080,90,1.12f))
        assertEquals(0,GlassTiming.left(15f,600,1080))
        assertEquals(480,GlassTiming.left(1060f,600,1080))
    }

    @Test fun longLoadingDoesNotConsumeReplyBudget() {
        val route = BixbyStages()
        route.update("PROCESSING","Loading",true,0L)
        route.update("PROCESSING","Reasoning",true,7600L)
        assertTrue(!route.timedOut(7600L))
        assertEquals(Stage.THINKING, route.update("RESPONDING","Streaming",true,7700L))
        assertTrue(!route.timedOut(7700L))
        assertEquals(Stage.ANSWER,route.update("RESPONDING","Completed",true,7790L))
        assertTrue(!route.timedOut(12000L))
        route.update("UNKNOWN","Unknown",true,13000L)
        assertTrue(route.timedOut(14201L))
    }

    @Test fun stalledLoadingStillFallsBackAndNewSpeechClearsTheTimer() {
        val route = BixbyStages()
        route.update("PROCESSING","Loading",true,0L)
        route.update("PROCESSING","Reasoning",true,8001L)
        assertTrue(route.timedOut(8001L))
        route.update("LISTENING","Empty",true,8020L)
        assertTrue(!route.timedOut(8020L))
    }

    @Test fun shortGapPreservesReplyButLongGapAndFreshSpeechDoNot() {
        val r = BixbyStages()
        r.update("RESPONDING","Streaming",true,0L)
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Streaming",true,520L))
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Streaming",false,600L))
        assertEquals(Stage.ANSWER,r.update("IDLE","Completed",true,696L))
        assertEquals(Stage.ANSWER,r.update("IDLE","Completed",false,750L))
        assertEquals(Stage.LISTENING,r.update("LISTENING","Empty",false,760L))
        r.update("RESPONDING","Streaming",true,800L)
        assertEquals(Stage.ANSWER,r.update("RESPONDING","Streaming",true,1350L))
        r.update("RESPONDING","Streaming",false,1400L)
        assertEquals(Stage.THINKING,r.update("RESPONDING","Streaming",false,1580L))
    }
}
