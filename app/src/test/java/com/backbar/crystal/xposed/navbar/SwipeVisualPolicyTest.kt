package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class SwipeVisualPolicyTest {
    @Test fun shortDragsAndGapsStayInTheirOwnCadenceWindow() {
        val cadence = SwipeCadence()
        for (rate in listOf(120,60,120)) {
            val step = 1_000_000_000L/rate
            for (i in 1..16) cadence.record(step*i,rate == 120)
            assertEquals(15,cadence.count)
            assertEquals(rate,cadence.fps)
            assertEquals(0,cadence.slow)
            cadence.record(step*16 + 160_000_000L,rate == 120)
            assertEquals(1,cadence.slow)
            assertEquals(160_000_000L,cadence.longest)
            assertTrue(cadence.fps < rate)
            cadence.reset()
            assertEquals(0,cadence.fps)
        }
    }

    @Test fun lowReaderRemainsClearWithButtonNavigationAndAResizedShade() {
        val density = 450f/160f
        for (windowGap in listOf(0,60,135)) {
            val bottom = 2340-windowGap-SwipeVisualPolicy.reserve(0,135,windowGap,density)
            val box = PillGeometry.calculateKeyguard(1080,1080,bottom)!!
            val margin = (bottom-box.bottom).toInt()
            val top = bottom - SwipeVisualPolicy.margin(0,margin,density) - (box.bottom-box.top)
            assertTrue(top > 2172f+3f*density)
            assertEquals(2205,bottom)
            assertTrue(top+(box.bottom-box.top) < bottom)
            assertEquals(margin,SwipeVisualPolicy.margin(2,margin,density))
        }
    }

    @Test fun missingDuplicateSignalsDoNotHideAConfirmedLockScreen() {
        fun show(panel: Boolean?, keyguard: Boolean?, bar: Int? = 1, locked: Boolean? = true,
                 occluded: Boolean? = false, fading: Boolean = false, doze: Boolean? = false,
                 other: Boolean = false) =
            SwipeVisualPolicy.eligible(bar,locked,occluded,fading,doze,panel,keyguard,other)
        assertTrue(show(false,null))
        assertTrue(show(null,false))
        assertFalse(show(null,null))
        assertFalse(show(false,true))
        assertFalse(show(true,false))
        assertFalse(show(false,false,other = true))
        assertFalse(show(false,false,doze = true))
        assertFalse(show(false,false,doze = null))
        assertFalse(show(false,false,locked = null))
        assertFalse(show(false,false,occluded = true))
        assertFalse(show(false,false,fading = true))
        for (state in listOf(null,0,2)) assertFalse(show(false,false,bar = state))
    }
    @Test fun buttonAndGestureNavigationUseTheVisibleWindowBottomOnlyOnce() {
        assertEquals(135,SwipeVisualPolicy.reserve(0,0,0,2.8125f))
        assertEquals(0,SwipeVisualPolicy.reserve(2,135,0,2.8125f))
        assertEquals(0,SwipeVisualPolicy.reserve(0,135,135,2.8125f))
        assertEquals(75,SwipeVisualPolicy.reserve(0,135,60,2.8125f))
        for (bottom in listOf(2340f,2205f)) {
            assertTrue(PillSwipeMotion.inLockBand(bottom-300f,bottom,2.8125f,2340))
            assertFalse(PillSwipeMotion.inLockBand(bottom+5f,bottom,2.8125f,2340))
            assertFalse(PillSwipeMotion.inLockBand(1410f,bottom,2.8125f,2340))
        }
    }

    @Test fun glassAndIndicatorStayVisibleForFullDragAndReturn() {
        for (h in listOf(1560, 2340, 3120)) {
            for (y in 0 until h) {
                assertEquals(1f, SwipeVisualPolicy.remaining(y.toFloat(), h), 0f)
                assertEquals(1f, SwipeVisualPolicy.remaining((h-1-y).toFloat(), h), 0f)
            }
            assertEquals(0f, SwipeVisualPolicy.remaining(h.toFloat(), h), 0f)
        }
    }

    @Test fun fullS23SwipeStaysVisibleWithBothNavigationModes() {
        val density = 2.8125f
        for (mode in listOf(0, 2)) for (gap in listOf(0, 60, 135)) {
            val h = 2340-gap
            val bottom = h-SwipeVisualPolicy.reserve(mode,135,gap,density)
            val box = PillGeometry.calculateKeyguard(1080,1080,bottom)!!
            val margin = SwipeVisualPolicy.margin(mode,(bottom-box.bottom).toInt(),density)
            val limit = bottom-margin-(box.bottom-box.top).toInt()
            for (dy in listOf(610f,900f,1170f,1755f,2106f,2340f,1170f,610f)) {
                val travel = PillSwipeMotion.travel(-dy,limit.toFloat())
                assertEquals(minOf(dy,limit.toFloat()),travel,0f)
                assertEquals(1f,SwipeVisualPolicy.appearance(travel,density) *
                    SwipeVisualPolicy.remaining(travel,h),0f)
                assertTrue(SwipeSheetGeometry.bottom(bottom-margin-travel,h.toFloat(),density)>0f)
            }
        }
    }

    @Test fun invalidSwipeGeometryCannotDraw() {
        assertEquals(0f, SwipeVisualPolicy.remaining(1f, 0), 0f)
        for (y in listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY, 2450f))
            assertEquals(0f, SwipeVisualPolicy.remaining(y, 2340), 0f)
    }
    @Test fun glassPillExposesTextureAndKeepsContrastWithoutIt() {
        for (style in 2..3) {
            val tint = SwipeVisualPolicy.pillTint(style,true)
            val fallback = SwipeVisualPolicy.pillTint(style,false)
            assertTrue(tint in 1..96)
            assertTrue(fallback in 128..220)
        }
        for (style in 0..1) {
            assertEquals(255,SwipeVisualPolicy.pillTint(style,false))
            assertEquals(92,SwipeVisualPolicy.pillTint(style,true))
        }
    }
    @Test fun softStartAndEnd() {
        assertEquals(0f, SwipeVisualPolicy.appearance(0f, 3f), 0f)
        assertEquals(.5f, SwipeVisualPolicy.appearance(18f, 3f), .001f)
        assertEquals(1f, SwipeVisualPolicy.appearance(36f, 3f), 0f)
        assertEquals(0f, SwipeVisualPolicy.appearance(Float.NaN, 3f), 0f)
    }
    @Test fun staleWallpaperFadesInsteadOfBlinking() {
        assertEquals(1f, SwipeVisualPolicy.textureOpacity(200L), 0f)
        assertEquals(.5f, SwipeVisualPolicy.textureOpacity(350L), .001f)
        assertEquals(0f, SwipeVisualPolicy.textureOpacity(500L), 0f)
        assertEquals(0f, SwipeVisualPolicy.textureOpacity(900L), 0f)
    }
    @Test fun nestedCancelDoesNotInterruptOriginalGesture() {
        assertFalse(SwipeVisualPolicy.acceptEvent(10L,"shade",10L,"panel",true))
        assertTrue(SwipeVisualPolicy.acceptEvent(10L,"shade",10L,"shade",true))
        assertTrue(SwipeVisualPolicy.acceptEvent(10L,"shade",10L,"panel",false))
        assertFalse(SwipeVisualPolicy.acceptEvent(10L,"shade",9L,"shade",false))
    }
    @Test fun blurIsLighterThanClearGlass() {
        assertTrue(SwipeVisualPolicy.pillTint(2,true) > SwipeVisualPolicy.pillTint(3,true))
    }
}
