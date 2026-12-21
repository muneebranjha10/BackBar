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

    @Test fun motionDataMatchesPreviewExport() {
        // CRC32 of the 22 x 81 x 5 preview values as little-endian floats.
        val crc = java.util.zip.CRC32()
        for (track in UnlockTracks.tracks) for (sample in track) {
            val bits = sample.toRawBits()
            for (shift in 0..24 step 8) crc.update((bits ushr shift) and 255)
        }
        assertEquals(2969094688L, crc.value)
    }

    @Test fun previewSamplesAndMidpointsMatchAll22Tracks() {
        val frames = UnlockTracks.tracks
        assertEquals(22, frames.size)
        for ((id, track) in frames.withIndex()) {
            assertEquals(405, track.size)
            val x = track[400] / 360f
            val y = track[401] / 792f
            val kind = when (id) {
                in 0..3 -> Kind.DOCK
                in 4..19 -> Kind.ICON
                else -> Kind.WIDGET
            }
            val tile = Pose(kind, x, y, (id / 4 - 1).coerceAtLeast(0), 4)
            for (step in 0..160) {
                val key = step / 2 * 5
                fun expected(channel: Int): Float {
                    val k = key + channel
                    return if (step % 2 == 0) track[k] else (track[k] + track[k+5]) * .5f
                }
                tile.sample(step / 160f)
                assertEquals(expected(0), (tile.dx + x) * 360f, .001f)
                assertEquals(expected(1), (tile.dy + y) * 792f, .001f)
                assertEquals(expected(2), tile.scale * track[402], .001f)
                assertEquals(expected(3), tile.alpha, .00001f)
                assertEquals(expected(4), tile.labelAlpha, .00001f)
            }
        }
    }

    @Test fun dockLeadsCaptionsFadeLaterAndWidgetsOverlap() {
        val dock = Pose(Kind.DOCK, 224f/360, 731f/792, 0, 4)
        val bottom = Pose(Kind.ICON, 55f/360, 579f/792, 0, 4)
        val top = Pose(Kind.ICON, 139f/360, 284f/792, 3, 4)
        val left = Pose(Kind.WIDGET, 98f/360, 149f/792, 0, 4)
        val right = Pose(Kind.WIDGET, 263f/360, 149f/792, 0, 4)
        dock.sample(.075f)
        bottom.sample(.075f)
        assertEquals(1f, dock.alpha, .001f)
        assertEquals(0f, bottom.alpha, .001f)
        dock.sample(.2f)
        assertTrue(dock.exposure > .5f)
        bottom.sample(.3f)
        assertTrue(bottom.alpha > .99f && bottom.labelAlpha == 0f)
        bottom.sample(.4f)
        assertTrue(bottom.labelAlpha in 0.1f..0.95f)
        top.sample(.4f)
        assertEquals(0f, top.alpha, 0f)
        left.sample(.625f)
        right.sample(.625f)
        assertTrue(left.alpha > right.alpha)
        left.sample(.7f)
        right.sample(.7f)
        assertTrue(left.dx > 0f && right.dx < 0f)
        assertTrue(165f + 360f * (right.dx - left.dx) < (left.scale + right.scale) * 72f)
        assertEquals(0f, right.exposure, 0f)
    }

    @Test fun everyLayoutEndsAtItsNativeGeometry() {
        for (kind in Kind.entries) for (rows in 1..8) {
            for (row in 0 until rows) for (column in 0..5) {
                val tile = Pose(kind, (column+.5f)/6, .8f-row*.08f, row, rows)
                tile.sample(0f)
                assertEquals(0f, tile.alpha, 0f)
                for (step in 0..120) {
                    tile.sample(step/120f)
                    assertTrue(tile.dx.isFinite() && tile.dy.isFinite())
                    assertTrue(tile.scale in .1f..1.003f && tile.alpha in 0f..1f)
                    assertTrue(tile.labelAlpha in 0f..1f && tile.exposure in 0f..1f)
                }
                assertEquals(0f, tile.dx, 0f)
                assertEquals(0f, tile.dy, 0f)
                assertEquals(1f, tile.scale, 0f)
                assertEquals(1f, tile.alpha, 0f)
            }
        }
    }

    @Test fun interruptedFramesStayVisibleAndSettleAtIdentity() {
        for (kind in Kind.values()) for (col in 0..3) for (row in 0..4) {
            val tile = Pose(kind,(col+.5f)/4,.85f-row*.15f,row,5)
            for (step in 0..120) {
                tile.sample(step/120f)
                assertTrue(tile.visibleScale() in .68f..1.12f)
                assertTrue(tile.travelX(1080f,200f) in -44f..44f)
                assertTrue(tile.travelY(2340f,250f) in -70f..70f)
            }
            assertEquals(1f,tile.visibleScale(),0f)
            assertEquals(0f,tile.travelX(1080f,200f),0f)
            assertEquals(0f,tile.travelY(2340f,250f),0f)
        }
    }
}
