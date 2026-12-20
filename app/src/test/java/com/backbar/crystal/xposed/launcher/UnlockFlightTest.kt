package com.backbar.crystal.xposed.launcher

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.xposed.launcher.UnlockFlight.Kind
import com.backbar.crystal.xposed.launcher.UnlockFlight.Pose
import org.junit.Assert.*
import org.junit.Test

class UnlockFlightTest {
    @Test fun speedIsSyncedAndIndependentOfRipple() {
        val level = GlassLevel.FLUID_UNLOCK_DURATION
        assertEquals(PrefKeys.FLUID_UNLOCK_DURATION, GlassPrefMapper.key(level))
        assertTrue(GlassPrefMapper.key(level) in SyncedPrefKeys.all)
        assertNotEquals(GlassPrefMapper.key(level), GlassPrefMapper.key(GlassLevel.UNLOCK_RIPPLE_DURATION))
        assertEquals(650L, UnlockFlight.duration(GlassPrefMapper.default(level)))
        assertEquals(650L, UnlockFlight.duration(Float.NaN))
        assertEquals(350L, UnlockFlight.duration(-1f))
        assertEquals(1000L, UnlockFlight.duration(2000f))
        for (ms in 350..1000 step 50) assertEquals(ms.toLong(), UnlockFlight.duration(ms.toFloat()))
    }

    @Test fun iconsEmergeFromClockAndDockLandsFirst() {
        val dock = Pose(Kind.DOCK, .15f, .92f, 0, 4, true)
        val bottom = Pose(Kind.ICON, .15f, .72f, 0, 4, true)
        val top = Pose(Kind.ICON, .15f, .36f, 3, 4, true)
        val widget = Pose(Kind.WIDGET, .25f, .18f, 0, 4, true)
        dock.sample(0f)
        assertEquals(184f/360, .15f+dock.dx, .001f)
        assertEquals(221f/792, .92f+dock.dy, .001f)
        assertEquals(.14f, dock.scale, .001f)
        listOf(dock, bottom, top, widget).forEach { it.sample(.4f) }
        assertEquals(0f, dock.dy, 0f)
        assertTrue(bottom.dy < 0f)
        assertEquals(0f, top.alpha, 0f)
        top.sample(.9f)
        widget.sample(.9f)
        assertEquals(0f, top.dy, 0f)
        assertTrue(widget.scale < 1f)
    }

    @Test fun everyLayoutEndsAtItsNativeGeometry() {
        for (kind in Kind.entries) for (rows in 1..8) for (dock in listOf(true,false)) {
            for (row in 0 until rows) for (column in 0..5) {
                val tile = Pose(kind, (column+.5f)/6, .8f-row*.08f, row, rows, dock)
                tile.sample(0f)
                assertEquals(0f, tile.alpha, 0f)
                for (step in 0..120) {
                    tile.sample(step/120f)
                    assertTrue(tile.dx.isFinite() && tile.dy.isFinite())
                    assertTrue(tile.scale in .14f..1f && tile.alpha in 0f..1f)
                }
                assertEquals(0f, tile.dx, 0f)
                assertEquals(0f, tile.dy, 0f)
                assertEquals(1f, tile.scale, 0f)
                assertEquals(1f, tile.alpha, 0f)
            }
        }
    }
}
