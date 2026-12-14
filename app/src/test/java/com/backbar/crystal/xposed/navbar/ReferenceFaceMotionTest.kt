package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class ReferenceFaceMotionTest {
    @Test fun sourceDimensionsAndTiming() {
        assertEquals(24f, ReferenceFaceMotion.GLYPH_DP, 0f)
        assertEquals(126f, ReferenceFaceMotion.CAPSULE_WIDTH_DP, 0f)
        assertEquals(35f, ReferenceFaceMotion.CAPSULE_HEIGHT_DP, 0f)
        assertEquals(.955f, ReferenceFaceMotion.breath(0L), .0001f)
        assertEquals(1f, ReferenceFaceMotion.breath(433L), .0001f)
        assertEquals(ReferenceFaceMotion.breath(0L), ReferenceFaceMotion.breath(867L), .0001f)
    }
    @Test fun visualTimeoutNeverExtendsAuthentication() {
        assertEquals(0f, ReferenceFaceMotion.opacity(0L), 0f)
        assertEquals(1f, ReferenceFaceMotion.opacity(200L), 0f)
        assertEquals(0f, ReferenceFaceMotion.opacity(5000L), 0f)
        assertEquals(0f, ReferenceFaceMotion.opacity(6000L), 0f)
    }
}
