package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class SwipeVisualPolicyTest {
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
}
