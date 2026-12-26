package com.backbar.crystal.xposed.apps

import org.junit.Assert.*
import org.junit.Test

class FinderMorphTest {
    @Test fun expansionSettlesAndNeverOvershoots() {
        var last = 0f
        for (ms in 0L..900L) {
            val p = FinderMorph.progress(ms)
            assertTrue(p in last..1f)
            assertTrue(FinderMorph.cancel(p) <= FinderMorph.text(p))
            assertTrue(FinderMorph.width(320f,44f,p) in 44f..320f)
            last = p
        }
        assertEquals(1f,last,0f)
        assertEquals(0f,FinderMorph.progress(0),0f)
        assertEquals(.4069f,FinderMorph.progress(100),.002f)
    }
    @Test fun revealWindowsAndNarrowHosts() {
        assertEquals(0f, FinderMorph.text(.25f),0f)
        assertEquals(0f, FinderMorph.cancel(.35f),0f)
        assertEquals(1f, FinderMorph.text(.7f),.001f)
        assertEquals(1f, FinderMorph.cancel(.8f),.001f)
        assertEquals(20f, FinderMorph.width(20f,44f,0f),0f)
        assertEquals(44f, FinderMorph.width(320f,44f,0f),0f)
    }
}
