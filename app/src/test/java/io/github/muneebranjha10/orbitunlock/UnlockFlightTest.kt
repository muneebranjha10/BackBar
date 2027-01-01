package io.github.muneebranjha10.orbitunlock

import io.github.muneebranjha10.orbitunlock.UnlockFlight.Kind
import io.github.muneebranjha10.orbitunlock.UnlockFlight.Pose
import org.junit.Assert.*
import org.junit.Test

class UnlockFlightTest {
    @Test fun invalidFrameSettlesAtHome() {
        for (kind in UnlockFlight.Kind.values()) {
            val pose = UnlockFlight.Pose(kind, .5f, .4f, 1, 4)
            pose.sample(.25f)
            pose.sample(Float.NaN)
            assertEquals(1f, pose.alpha, .00001f)
            assertEquals(1f, pose.scale, .00001f)
            assertEquals(0f, pose.dx, .00001f)
            assertEquals(0f, pose.dy, .00001f)
            assertEquals(0f, pose.exposure, .00001f)
        }
    }

    @Test fun allSpeedSettingsAreInRange() {
        assertEquals(650, UnlockFlight.DEFAULT_MS)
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

    @Test fun smallGridInsetsPreserveEntryOrder() {
        for(i in 0..21) {
            val t=UnlockTracks.tracks[i]
            val kind=when(i) { in 0..3 -> Kind.DOCK; in 4..19 -> Kind.ICON; else -> Kind.WIDGET }
            for (shift in listOf(-9f, 9f)) {
                val x=(t[400]+shift)/360f
                val pose=Pose(kind,x,t[401]/792f,(i/4-1).coerceAtLeast(0),4)
                for(k in 0..80) {
                    pose.sample(k/80f)
                    assertEquals(t[k*5+3],pose.alpha,.00001f)
                    assertEquals(t[k*5+4],pose.labelAlpha,.00001f)
                }
                assertEquals(0f,pose.dx,0f)
            }
        }
    }

    @Test fun sixRowsHaveIndependentStartsAndNoUpwardJumpAtHandoff() {
        for (x in listOf(55,139,224,309)) {
            var previous=-1
            for(row in 0..5) {
                val y=(1115f-row*190f)/1560f
                val p=Pose(Kind.ICON,x/360f,y,row,6)
                var start=-1
                for(i in 0..160) {
                    p.sample(i/160f)
                    if (start<0 && p.alpha>.5f) start=i
                    if (p.alpha>.5f) assertTrue(p.dy<=.01f)
                    if (i==159) assertTrue(kotlin.math.abs(p.dy)<.004f)
                }
                assertTrue(start>previous)
                previous=start
                assertEquals(0f,p.dy,0f)
            }
        }
        val bar=Pose(Kind.BAR,.5f,.83f,0,6)
        for(i in 0..160) {
            bar.sample(i/160f)
            assertTrue(bar.dy in 0f..0.02f && bar.dx==0f)
        }
    }

    @Test fun wakeRetriesExpireAndCanBeCancelled() {
        val window = WakeWindow()
        assertFalse(window.active(0))
        window.open(1000)
        assertTrue(window.active(1200))
        assertFalse(window.active(1440))
        window.open(1500)
        window.clear()
        assertFalse(window.active(1501))
    }

    @Test fun disablingTrailsPreservesThePathAndCaption() {
        val pose = Pose(Kind.ICON, .4f, .7f, 0, 4)
        var exposed = false
        for (frame in 0..160) {
            val t = frame / 160f
            pose.sample(t)
            exposed = exposed || pose.exposure > 0f
            val original = listOf(pose.dx, pose.dy, pose.scale, pose.alpha, pose.labelAlpha)
            pose.sample(t, false)
            assertEquals(0f, pose.exposure, 0f)
            assertEquals(original, listOf(pose.dx, pose.dy, pose.scale, pose.alpha, pose.labelAlpha))
        }
        assertTrue(exposed)
    }
}
