package com.backbar.crystal.xposed

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.domain.model.GlassToggle
import org.junit.Assert.*
import org.junit.Test

class SamsungTabsTest {
    @Test fun tabsAreIndividuallyOptInAndSynced() {
        val toggles = listOf(GlassToggle.PHONE_TABS,GlassToggle.CLOCK_TABS,GlassToggle.VOICEMAIL_TAB)
        val keys = toggles.map { GlassPrefMapper.key(it) }
        assertEquals(3,keys.distinct().size)
        assertTrue(keys.all { it in SyncedPrefKeys.all })
        assertTrue(toggles.none { GlassPrefMapper.default(it) })
    }

    @Test fun extraSlotNeverDuplicatesOrReplacesANativeTab() {
        for (phone in listOf(true,false)) for (count in 0..6)
            for (enabled in listOf(true,false)) for (ready in listOf(true,false)) {
                val wanted = phone && count == 3 && enabled && ready
                assertEquals(wanted,TabSlots.extra(phone,count,enabled,ready))
            }
    }

    @Test fun centerRoundTripInBothLayoutDirections() {
        for (width in listOf(577,866,1080,1440)) for (rtl in listOf(true,false))
            for (n in 3..6) for (i in 0 until n) {
                val step = width.toFloat()/n
                val x = TabSlots.center(i,step,n,rtl)
                assertEquals(i, TabSlots.index(x,width,n,rtl))
                assertEquals(x, TabSlots.follow(x+.3f*step,.3f,step,n),.001f)
            }
        assertEquals(-1,TabSlots.index(Float.NaN,1080,4,false))
        assertEquals(-1,TabSlots.index(0f,0,4,true))
    }

    @Test fun dragAtEitherEdgeStaysInsideTheBar() {
        for (n in 3..6) {
            assertEquals(100f,TabSlots.follow(-1000f,.4f,200f,n),0f)
            assertEquals(n*200f-100f,TabSlots.follow(5000f,-.2f,200f,n),0f)
            for(x in -200..1400) {
                val center=TabSlots.follow(x.toFloat(),.35f,200f,n)
                assertTrue(center in 100f..(n*200f-100f))
            }
        }
    }

    @Test fun cancellationAndVerticalMotionNeverCommit() {
        assertTrue(TabSlots.reject(2, 200f,0f,0f,160,20))
        assertTrue(TabSlots.reject(1, 10f,55f,80f,160,20))
        assertTrue(TabSlots.reject(1, 300f,100f,190f,160,20))
        assertFalse(TabSlots.reject(1, 300f,10f,90f,160,20))
    }
}
