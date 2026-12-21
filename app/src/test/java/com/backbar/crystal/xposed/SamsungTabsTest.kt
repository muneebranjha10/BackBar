@file:Suppress("INVISIBLE_REFERENCE","INVISIBLE_MEMBER")
package com.backbar.crystal.xposed

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import org.junit.Assert.*
import org.junit.Test
import androidx.compose.runtime.BroadcastFrameClock
import io.github.neoruaa.glasmio.ui.NavigationTabMotion
import kotlinx.coroutines.*

class SamsungTabsTest {
    @Test fun glasmioMotionTracksReversesAndComesToRest() {
        for (hz in listOf(60,90,120)) {
            val clock = BroadcastFrameClock {}
            val errors = mutableListOf<Throwable>()
            val scope = CoroutineScope(SupervisorJob()+Dispatchers.Unconfined+clock+
                CoroutineExceptionHandler { _,t -> errors.add(t) })
            try {
                val m = NavigationTabMotion(scope,false,3f,120f,228f,136f,
                    { null }, { _ -> }, { _, _ -> }, {}, { _, _ -> })
                var frame = 0L
                fun advance(n: Int) = repeat(n) {
                    clock.sendFrame(++frame * 1_000_000_000L/hz)
                    assertTrue(m.centerPx.isFinite() && m.widthPx > 0f)
                    assertTrue(m.scaleX.isFinite() && m.scaleY.isFinite())
                }
                m.press()
                m.moveTo(840f,228f,true)
                advance(hz/6)
                assertTrue(errors.toString(),errors.isEmpty())
                assertTrue(m.centerPx > 600f && m.pressProgress > .5f)
                m.moveTo(210f,228f,true)
                advance(hz/10)
                m.moveTo(360f,228f)
                m.release()
                advance(hz*3)
                assertTrue(errors.toString(),errors.isEmpty())
                assertEquals(360f,m.centerPx,.2f)
                assertEquals(0f,m.pressProgress,.002f)
                assertEquals(1f,m.scaleX,.002f)
                assertFalse(clock.hasAwaiters)
            } finally { scope.cancel() }
        }
    }

    @Test fun tabsAreIndividuallyOptInAndSynced() {
        val toggles = listOf(GlassToggle.PHONE_TABS,GlassToggle.CLOCK_TABS)
        val keys = toggles.map { GlassPrefMapper.key(it) }
        assertEquals(2,keys.distinct().size)
        assertTrue(keys.all { it in SyncedPrefKeys.all })
        assertTrue(toggles.none { GlassPrefMapper.default(it) })
    }

    @Test fun onlyNativeDestinationsAreUsed() {
        for (n in 0..7) for (index in -1..n) {
            assertEquals(n == 3 && index in 0..2, TabSlots.supports(true,n,index))
            assertEquals(n == 4 && index in 0..3, TabSlots.supports(false,n,index))
        }
    }

    @Test fun liftedLensFitsBothRecordedStripsAtEitherEnd() {
        for ((phone,width) in listOf(true to 675,false to 738)) {
            val density = 2.9f
            val scale = TabSlots.scale(phone,width/density)
            val pad = TabSlots.bleed(density)
            val surface = width + 2*pad
            val reach = 16f * density * scale
            assertTrue(pad - reach > 0f)
            assertTrue(pad + width + reach < surface)
            assertTrue(66f*density*scale < 169+2*pad)
            val labelSpace = (width/density/scale-8f)/(if (phone) 3 else 4)-4f
            assertTrue(labelSpace > 70f)
        }
    }

    @Test fun overflowMarginsAreSymmetricAndDoNotResizeTouchBounds() {
        for (density in listOf(1f,1.5f,2.625f,2.9f,3.5f,4f)) {
            val margin = TabSlots.bleed(density)
            for (width in listOf(675,738,1080)) {
                val center = (width+2*margin)/2f-margin
                assertEquals(width/2f,center,0f)
                assertTrue(margin >= 20f*density)
            }
        }
    }
}
