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

    @Test fun canvasTracksNativeCenterWithoutClippingLift() {
        for (height in listOf(164,169,177)) for (top in listOf(420,1910,2104)) {
            for (density in listOf(2.8125f,2.9f,3f)) {
                val canvas = (TabSlots.CANVAS_DP*density).toInt()
                val y = TabSlots.top(top,height,canvas)
                assertEquals(top+height/2f,y+canvas/2f,.51f)
                val expanded = (50f+16f)*density*1.15f
                assertTrue(expanded < canvas)
                assertTrue(expanded > height)
            }
        }
    }

    @Test fun drawingSpaceDoesNotInterceptOtherControls() {
        for (d in listOf(1f,2.8125f,2.9f,3f)) {
            val h = (TabSlots.CANVAS_DP*d).toInt()
            for (w in listOf(1080,1440,2400)) {
                assertTrue(TabSlots.hit(w/2f,h/2f,w,h,d))
                assertFalse(TabSlots.hit(0f,h/2f,w,h,d))
                assertFalse(TabSlots.hit(w-1f,h/2f,w,h,d))
                assertFalse(TabSlots.hit(w/2f,2f,w,h,d))
                assertFalse(TabSlots.hit(w/2f,h-2f,w,h,d))
                assertFalse(TabSlots.hit(Float.NaN,h/2f,w,h,d))
            }
        }
    }

    @Test fun bothEndTabsAcceptTouchesAtTheSampleMargin() {
        val d = 3f
        val w = 1080
        val h = TabSlots.CANVAS_DP * 3
        for (x in listOf(61,205,540,875,1019)) assertTrue(TabSlots.hit(x.toFloat(),h/2f,w,h,d))
        for (x in listOf(59,1021)) assertFalse(TabSlots.hit(x.toFloat(),h/2f,w,h,d))
    }

    @Test fun recordingFailureDropsOnlyTheSampleAndCanRecover() {
        val gate = TabCaptureGate()
        var now = 100L
        var failures = 0
        var frames = 0
        gate.capture({now},{ throw IllegalStateException("Recording currently in progress") },{ failures++ })
        assertEquals(1,failures)
        assertEquals(250L,gate.delay(now))
        gate.capture({now},{frames++},{fail()})
        assertEquals(0,frames)
        now += 250
        gate.capture({now},{frames++},{fail()})
        assertEquals(1,frames)
        assertEquals(0L,gate.delay(now))
    }

    @Test fun nestedBackdropReplayNeverEntersTheRendererTwice() {
        val gate = TabCaptureGate()
        var frames = 0
        gate.capture({0L},{
            gate.capture({1L},{fail("recursive redraw")},{fail()})
            frames++
        },{fail()})
        assertEquals(1,frames)
    }

    @Test fun slowOrUnavailableBackdropsBackOffWithoutBlockingInput() {
        val gate = TabCaptureGate()
        var now = 0L
        gate.capture({now},{now+=12},{fail()})
        assertEquals(64L,gate.delay(now))
        for (delay in listOf(250L,500L,1000L,2000L,2000L)) {
            now += gate.delay(now)
            gate.capture({now},{throw IllegalArgumentException("hardware bitmap")},{})
            assertEquals(delay,gate.delay(now))
        }
    }

    @Test fun previewAndNativeDestinationsShareKeysAndSymbols() {
        for (phone in listOf(true,false)) {
            val demo = com.backbar.crystal.ui.components.samsungTabItems(phone)
            val actual = com.backbar.crystal.ui.components.samsungTabItems(phone) { "Native $it" }
            val labels = if (phone) listOf("Keypad","Recents","Contacts")
                else listOf("Alarm","World clock","Stopwatch","Timer")
            assertEquals(labels,demo.map { it.label })
            assertEquals(labels.indices.toList(),demo.map { it.key })
            assertEquals(demo.map { it.symbol },actual.map { it.symbol })
            for (tab in actual) {
                assertEquals("Native ${tab.key}",tab.label)
                assertTrue(TabSlots.supports(phone,actual.size,tab.key))
            }
        }
    }

    @Test fun fastBackdropCanRunAtEveryDisplayTick() {
        for (hz in listOf(60,90,120)) {
            val gate = TabCaptureGate()
            var frames = 0
            repeat(hz*5) { i ->
                var now = i*1000L/hz
                gate.capture({now},{frames++; now+=2},{fail()})
            }
            assertEquals(hz*5,frames)
        }
    }

    @Test fun reopeningClearsEvenTheLongestRetryDelay() {
        val gate = TabCaptureGate()
        var now = 0L
        repeat(4) {
            now += gate.delay(now)
            gate.capture({now},{throw IllegalStateException()},{})
        }
        assertEquals(2000L,gate.delay(now))
        gate.resume()
        assertEquals(0L,gate.delay(now))
        var rendered = false
        gate.capture({now},{rendered = true},{fail()})
        assertTrue(rendered)
    }

    @Test fun requestHighestCompatibleRateUpTo120() {
        assertEquals(120f,TabSlots.refreshRate(floatArrayOf(60f,120f,90f)),0f)
        assertEquals(119.88f,TabSlots.refreshRate(floatArrayOf(119.88f,60f)),0f)
        assertEquals(90f,TabSlots.refreshRate(floatArrayOf(60f,90f)),0f)
        assertEquals(60f,TabSlots.refreshRate(floatArrayOf(60f)),0f)
        assertEquals(0f,TabSlots.refreshRate(floatArrayOf(Float.NaN,0f)),0f)
    }

    @Test fun coldStartAndRepeatedReturnsAllowAnImmediateFirstSample() {
        for (mode in listOf("new process", "same window")) {
            var gate = TabCaptureGate()
            var firstSamples = 0
            repeat(30) { pass ->
                val now = pass * 30L
                if (mode == "new process") gate = TabCaptureGate() else gate.resume()
                gate.capture({now},{firstSamples++},{fail()})
                gate.capture({now+8},{throw IllegalStateException()},{})
                assertTrue(gate.delay(now+10) > 0L)
            }
            assertEquals(30,firstSamples)
        }
    }
}
