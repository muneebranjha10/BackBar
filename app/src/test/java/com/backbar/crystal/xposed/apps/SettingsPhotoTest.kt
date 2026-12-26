package com.backbar.crystal.xposed.apps

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PhotoFit
import com.backbar.crystal.domain.model.GlassToggle
import org.junit.Assert.*
import org.junit.Test

class SettingsPhotoTest {
    @Test fun offUntilChosen() {
        assertFalse(GlassPrefMapper.default(GlassToggle.SETTINGS_PHOTO))
        assertEquals(PrefKeys.SETTINGS_PHOTO, GlassPrefMapper.key(GlassToggle.SETTINGS_PHOTO))
        assertTrue(PrefKeys.SETTINGS_PHOTO in SyncedPrefKeys.all)
    }
    @Test fun onlyHomepageOffersPicker() {
        assertTrue(SettingsPhotoPolicy.home("TopLevelSettings"))
        assertTrue(SettingsPhotoPolicy.home("SecTopLevelSettings"))
        assertFalse(SettingsPhotoPolicy.home("DisplaySettings"))
        assertTrue(SettingsPhotoPolicy.dashboard("DisplaySettings"))
        for (page in listOf("ConfirmLockPassword", "AccountSettings", "Unknown", "SecuritySettings"))
            assertFalse(SettingsPhotoPolicy.dashboard(page))
    }
    @Test fun fitCoversListAfterRotationWithoutStretching() {
        for ((w,h) in listOf(4000 to 2000, 900 to 2400, 1080 to 2340, 200 to 200))
            for ((x,y) in listOf(1080 to 2340, 2340 to 1080, 750 to 970)) {
                val s = PhotoFit.cover(w,h,x,y)
                assertTrue(w*s >= x-.01f && h*s >= y-.01f)
                assertTrue(kotlin.math.abs(w*s-x)<.01f || kotlin.math.abs(h*s-y)<.01f)
            }
    }
    @Test fun importsBoundMemoryAndAvoidEnlargingSmallPhotos() {
        assertEquals(1f, PhotoFit.resize(720,960),0f)
        for ((w,h) in listOf(3840 to 2160, 6000 to 6000, 2100 to 12600)) {
            val s = PhotoFit.resize(w,h)
            assertTrue(maxOf(w,h)*s <= 2560.01f)
            assertTrue(w*s*h*s <= 3200001f)
        }
    }
    @Test(expected = IllegalArgumentException::class)
    fun invalidDimensions() { PhotoFit.cover(0,200,1080,2340) }
}

class PhotoSectionTest {
    @Test fun spacersAreNeverCards() {
        for (density in listOf(1f, 2.625f, 3f, 4f)) {
            assertFalse(PhotoSection.row((20*density).toInt(),density,true))
            assertTrue(PhotoSection.row((52*density).toInt(),density,true))
            assertFalse(PhotoSection.row((52*density).toInt(),density,false))
        }
    }

    @Test fun groupNeighborsAcrossHairlinesButNotAcrossSections() {
        assertTrue(PhotoSection.joined(0, 2.625f))
        assertTrue(PhotoSection.joined(2, 2.625f))
        assertFalse(PhotoSection.joined(51, 2.625f))
        assertFalse(PhotoSection.joined(-50, 2.625f))
    }

    @Test fun sectionEndsFitNarrowAndShortRows() {
        assertEquals(63f,PhotoSection.radius(945,132,3f),.01f)
        assertTrue(PhotoSection.radius(500,72,3f) < 36f)
        assertEquals(25f,PhotoSection.radius(50,150,3f),.01f)
    }
}
