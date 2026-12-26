package com.backbar.crystal.assistant

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import org.junit.Assert.*
import org.junit.Test

class AssistantMotionTest {
    @Test fun staleEffectsAreSkippedAndBixbyStatesAreVerified() {
        assertTrue(AssistantMotion.fresh(500,500))
        assertFalse(AssistantMotion.fresh(500,499))
        assertFalse(AssistantMotion.fresh(500,801))
        assertTrue(CompactAssistantState.supports(setOf("IDLE","LISTENING","PROCESSING")))
        assertTrue(CompactAssistantState.supports(setOf("NONE","LISTENING","RESPONDING")))
        assertFalse(CompactAssistantState.supports(setOf("IDLE","PROCESSING")))
        assertFalse(CompactAssistantState.supports(setOf("LISTENING","IDLE")))
    }

    @Test fun onlyUnlockedPowerAssistantGetsALight() {
        for (request in -1..12) for (awake in listOf(false,true))
            for (locked in listOf(false,true)) for (display in 0..1)
                for (motion in listOf(false,true)) {
                    assertEquals(request == 6 && awake && !locked && display == 0 && motion,
                        AssistantMotion.eligible(request,awake,locked,display,motion))
                }
    }

    @Test fun interventionIsOptInAndSynced() {
        assertFalse(GlassPrefMapper.default(GlassToggle.ASSISTANT_LIGHT))
        assertEquals(PrefKeys.ASSISTANT_LIGHT,GlassPrefMapper.key(GlassToggle.ASSISTANT_LIGHT))
        assertTrue(PrefKeys.ASSISTANT_LIGHT in SyncedPrefKeys.all)
        assertFalse(RecommendedGlassPreset.values().containsKey(PrefKeys.ASSISTANT_LIGHT))
        assertEquals(GlassToggle.entries.size,GlassToggle.entries.map { GlassPrefMapper.key(it) }.distinct().size)
    }

    @Test fun discardStaleOrInterruptedVisual() {
        val t = 5000L
        val now = t + AssistantMotion.DURATION
        assertTrue(AssistantMotion.current(t,now,true,true,false))
        assertFalse(AssistantMotion.current(t,now,false,true,false))
        assertFalse(AssistantMotion.current(t,now,true,false,false))
        assertFalse(AssistantMotion.current(t,now,true,true,true))
        assertFalse(AssistantMotion.current(t,t-1,true,true,false))
        assertFalse(AssistantMotion.current(t,t+3001,true,true,false))
    }

    @Test fun clockDoesNotDependOnDisplayRefreshRate() {
        assertTrue(AssistantMotion.DURATION in 2000L..3000L)
        for (rate in listOf(30,60,90,120,144)) {
            var previous = 0f
            for (n in 0..3*rate) {
                val time = AssistantMotion.seconds(n*1000L/rate)
                assertTrue(time >= previous)
                previous = time
            }
            assertEquals(2.45f,previous,.0001f)
        }
    }

    @Test fun usePhysicalKeyOrBoundedFallback() {
        assertEquals(.4f,AssistantMotion.origin(936f,2340),.0001f)
        for (v in listOf(-1f,0f,Float.NaN,Float.POSITIVE_INFINITY,2100f))
            assertEquals(.35f,AssistantMotion.origin(v,2340),0f)
        assertEquals(.35f,AssistantMotion.origin(936f,0),0f)
    }
}
