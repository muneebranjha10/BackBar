package com.backbar.crystal.xposed.systemui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPolicyTest {
    @Test fun sharedLockAndDedicatedLockAreDifferentSources() {
        assertTrue(WallpaperPolicy.sameTexture(-42,-42,0,0))
        assertTrue(WallpaperPolicy.sameTexture(42,42,0,0))
        assertFalse(WallpaperPolicy.sameTexture(-42,42,0,0))
        assertFalse(WallpaperPolicy.sameTexture(-42,-42,0,1))
        assertFalse(WallpaperPolicy.sameTexture(Int.MIN_VALUE,Int.MIN_VALUE,0,0))
        assertFalse(WallpaperPolicy.sameTexture(null,0,0,0))
    }
    @Test fun staticLockRequiresAConfirmedCurrentWallpaperAndNeverUsesVideoPreview() {
        assertEquals("file",LiveGlassPolicy.choose("file",false,null,"old",false,true))
        assertEquals("engine",LiveGlassPolicy.choose("file",false,"engine","old",false,true))
        assertEquals(null,LiveGlassPolicy.choose("file",false,"engine","old",false,false))
        assertEquals(null,LiveGlassPolicy.choose(null,false,null,"old",false,true))
        assertEquals("selected",LiveGlassPolicy.choose("selected",true,"engine","old",false,true))
        assertEquals("motion",LiveGlassPolicy.choose("file",false,"engine","motion",true,true))
        assertEquals(null,LiveGlassPolicy.choose("file",false,null,null,true,true))
    }

    @Test fun changingWallpaperSourceDoesNotReuseAnEqualNumericId() {
        assertEquals(11,WallpaperPolicy.sourceId(11,8))
        assertEquals(11,WallpaperPolicy.sourceId(11,42))
        assertEquals(-11,WallpaperPolicy.sourceId(-1,11))
        assertEquals(null,WallpaperPolicy.sourceId(-1,-1))
        assertEquals(null,WallpaperPolicy.sourceId(0,11))
    }

    @Test fun geometryIsScopedToTheExactLockService() {
        val pkg = "com.miui.miwallpaper.geometry"
        val engine = "$pkg.superwallpaper.GeometrySuperWallpaper"
        assertEquals(pkg,LockFrost.provider(pkg,engine))
        assertEquals(null,LockFrost.provider(pkg,"$engine.Other"))
        assertEquals(null,LockFrost.provider("other",engine))
        assertEquals(null,LockFrost.provider(null,null))
        assertEquals(LockFrost.PACKAGE,LockFrost.provider(LockFrost.PACKAGE,"Samsung"))
    }

    @Test fun liveWallpaperCanBridgeADroppedSampleOnlyInTheSameSession() {
        assertTrue(LockFrost.current(0,true))
        assertTrue(LockFrost.current(LockFrost.TIMEOUT + LiveGlassPolicy.RETRY,true))
        assertTrue(LockFrost.current(1600,true))
        assertFalse(LockFrost.current(1601,true))
        assertFalse(LockFrost.current(1,false))
        assertFalse(LockFrost.current(-1,true))
    }

    @Test fun liveFrostRequiresVisiblePrimaryLockWallpaperAndAPromptSameUidReply() {
        assertTrue(LockFrost.eligible(true,false,true,true,true))
        assertFalse(LockFrost.eligible(false,false,true,true,true))
        assertFalse(LockFrost.eligible(true,true,true,true,true))
        assertFalse(LockFrost.eligible(true,false,false,true,true))
        assertFalse(LockFrost.eligible(true,false,true,false,true))
        assertFalse(LockFrost.eligible(true,false,true,true,false))
        assertTrue(LockFrost.accepts(123,123,3,3,99))
        assertFalse(LockFrost.accepts(-1,-1,3,3,99))
        assertFalse(LockFrost.accepts(123,122,3,3,99))
        assertFalse(LockFrost.accepts(123,123,3,4,99))
        assertFalse(LockFrost.accepts(123,123,3,3,501))
        assertFalse(LockFrost.accepts(123,123,3,3,-1))
    }

    @Test fun boundLiveFrostAcrossPhoneAndSquareWallpaperSizes() {
        for ((w,h) in listOf(1080 to 2340,1440 to 3200,2160 to 2340,1080 to 1080,2340 to 1080)) {
            val b = LockFrost.grid(w,h)!!
            assertTrue(b.w*b.h <= 14000)
            assertTrue(kotlin.math.abs(b.w.toFloat()/b.h - w.toFloat()/h) < .04f)
            assertTrue(LockFrost.valid(b.w,b.h,b.w*b.h))
        }
        assertTrue(LockFrost.grid(0,2000) == null)
        assertFalse(LockFrost.valid(80,176,14080))
        assertFalse(LockFrost.valid(70,170,7))
        assertFalse(LockFrost.valid(Int.MAX_VALUE,Int.MAX_VALUE,1))
    }

    @Test fun liveFrostPreservesSolidHueBlursDetailsAndTracksMotion() {
        val w = 64
        val h = 132
        val green = 0xff26ba79.toInt()
        val field = IntArray(w*h) { green }
        LockFrost.soften(field,w,h)
        assertTrue(field.all { it == green })
        val stripes = IntArray(w*h) { if (it%2 == 0) -1 else 0xff000000.toInt() }
        LockFrost.soften(stripes,w,h)
        for (x in 3..60) assertEquals(128, stripes[w*10+x] and 255)
        fun edge(boundary: Int) = IntArray(w*h) { if (it%w < boundary) green else 0xff180a23.toInt() }
            .also { LockFrost.soften(it,w,h) }
        val a = edge(19)
        val b = edge(42)
        assertEquals(green,b[31])
        assertTrue(a[31] != b[31] && a[18] != green && a[w-1] == b[w-1])
    }

    @Test fun activeSamsungEnginesAreIdentifiedWithoutTreatingEveryPhotoAsLive() {
        val path = "com.android.systemui.wallpaper.engines."
        for (engine in listOf("video.VideoEngine", "gif.GifEngine", "theme.MotionEngine",
                "theme.AnimatedEngine", "multipack.TransitionEngine"))
            assertTrue(LiveGlassPolicy.animated(path + engine))
        assertFalse(LiveGlassPolicy.animated(path + "image.ImageEngine"))
        assertFalse(LiveGlassPolicy.animated("outside.video.VideoEngine"))
        assertFalse(LiveGlassPolicy.animated(null))
    }

    @Test fun motionBeatsStaticPreviewButNeverOverridesAPickedPhoto() {
        fun choose(pick: Boolean, animated: Boolean, frame: String?) =
            LiveGlassPolicy.choose("photo", pick, "tracker", frame, animated)
        assertEquals("photo", choose(true,true,"video"))
        assertEquals(null, choose(false,false,"snapshot"))
        assertEquals("tracker", choose(false,true,null))
        repeat(30) { assertEquals("v$it", choose(false,true,"v$it")) }
        assertEquals(null, LiveGlassPolicy.choose(null,false,null,"snapshot",false))
        assertEquals(null, LiveGlassPolicy.choose("photo",false,null,null,true))
        assertTrue(LiveGlassPolicy.choose<String>(null,false,null,null,true) == null)
    }

    @Test fun staticGlassRequiresAReadableSelectedPhoto() {
        for (tracked in listOf(null,"tracker")) for (candidate in listOf(null,"copy")) {
            assertEquals(null,LiveGlassPolicy.choose("auto",false,tracked,candidate,false))
            assertEquals(null,LiveGlassPolicy.choose(null,true,tracked,candidate,false))
            assertEquals("manual",LiveGlassPolicy.choose("manual",true,tracked,candidate,false))
        }
    }

    @Test fun samplerRequiresDemandAndStopsOnSleepOrUserSwitch() {
        assertTrue(LiveGlassPolicy.refresh(false,true,false,true))
        assertTrue(LiveGlassPolicy.refresh(false,false,true,true))
        assertFalse(LiveGlassPolicy.refresh(true,true,false,true))
        assertFalse(LiveGlassPolicy.refresh(false,false,false,true))
        assertFalse(LiveGlassPolicy.refresh(false,true,true,false))
        fun allow(age: Long, user: Int? = 0, on: Boolean = true, doze: Boolean = false,
                  visible: Boolean = true, enabled: Boolean = true) =
            LiveGlassPolicy.active(on,doze,enabled,visible,age,0,user)
        assertTrue(allow(0))
        assertTrue(allow(1200))
        assertFalse(allow(-1))
        assertFalse(allow(1501))
        assertFalse(allow(10,10))
        assertFalse(allow(10,null))
        assertFalse(allow(10, on = false))
        assertFalse(allow(10, doze = true))
        assertFalse(allow(10, visible = false))
        assertFalse(allow(10, enabled = false))
        assertTrue(LiveGlassPolicy.PERIOD >= 80L)
        assertTrue(LiveGlassPolicy.RETRY >= 500L)
    }

    @Test fun staticCopiesRestUntilRefreshOrRelock() {
        assertFalse(WallpaperPolicy.refreshDue(false, 59_999, true, false, true))
        assertTrue(WallpaperPolicy.refreshDue(false, 60_000, true, false, true))
        assertTrue(WallpaperPolicy.refreshDue(true, 20, true, false, true))
        assertTrue(WallpaperPolicy.refreshDue(false, 1_000, false, false, true))
    }

    @Test fun gestureSamplesStaySmallOnLargeDisplays() {
        assertEquals(640f, WallpaperPolicy.scale(1440, 3200) * 3200f, .01f)
        assertEquals(640f, WallpaperPolicy.scale(3200, 1440) * 3200f, .01f)
        assertEquals(2160f, WallpaperPolicy.scale(1440, 3200, cover = true) * 3200f, .01f)
        assertEquals(1f, WallpaperPolicy.scale(320, 540), 0f)
        assertEquals(0f, WallpaperPolicy.scale(0, 540), 0f)
    }

    @Test fun localPreviewThrottlesRetriesEvenIfTheBridgeRejectedIt() {
        for (tick in 1..6) {
            assertFalse(WallpaperPolicy.refreshDue(false, tick * 1500L, true, false))
        }
        assertTrue(WallpaperPolicy.refreshDue(false, 10_000, true, false))
        assertTrue(WallpaperPolicy.refreshDue(false, 1500, false, false))
        assertFalse(WallpaperPolicy.refreshDue(false, 250, false, false))
    }

    @Test fun frozenSurfaceStaysAfterUnlockAndNextLockCanRefreshImmediately() {
        assertFalse(WallpaperPolicy.refreshDue(false, 60_000, true, true))
        assertTrue(WallpaperPolicy.refreshDue(true, 50, true, false))
    }

    @Test fun sharedWallpaperRequiresKnownHomeAndNoSeparateLock() {
        assertTrue(WallpaperPolicy.sharedLock(-1,37,false))
        assertFalse(WallpaperPolicy.sharedLock(39,37,false))
        assertFalse(WallpaperPolicy.sharedLock(-1,37,true))
        assertFalse(WallpaperPolicy.sharedLock(-1,-1,false))
        assertFalse(WallpaperPolicy.sharedLock(0,37,false))
    }

    @Test fun eachSurfaceCanLoadWithoutEnablingTheOtherTwo() {
        assertTrue(WallpaperPolicy.allowGlass(true,false,true,false,false))
        assertTrue(WallpaperPolicy.allowGlass(true,false,false,true,false))
        assertTrue(WallpaperPolicy.allowGlass(true,false,false,false,true))
        assertFalse(WallpaperPolicy.allowGlass(true,true,true,true,true))
        assertFalse(WallpaperPolicy.allowGlass(false,false,true,true,true))
        assertFalse(WallpaperPolicy.allowGlass(true,false,false,false,false))
    }

    @Test fun rejectLatePhotoAfterChangeSwitchOrSleep() {
        assertTrue(WallpaperPolicy.sameRequest(4,4,0,0,true))
        assertFalse(WallpaperPolicy.sameRequest(5,4,0,0,true))
        assertFalse(WallpaperPolicy.sameRequest(4,4,10,0,true))
        assertFalse(WallpaperPolicy.sameRequest(4,4,0,0,false))
        assertFalse(WallpaperPolicy.sameRequest(4,4,-1,-1,true))
        assertEquals(listOf(250L,650L,1500L,3000L,null),(0..4).map { WallpaperPolicy.retryDelay(it) })
    }
}
