package com.backbar.crystal.xposed.systemui
import org.junit.Assert.*
import org.junit.Test
class NotificationSpringTest {
    @Test fun boundedNativeGeometry() {
        var previous=0f
        for(i in 0..1000) {
            val p=NotificationSpring.progress(i/1000f)
            assertTrue(p in 0f..1f)
            assertTrue(p>=previous-.000001f)
            previous=p
        }
        assertEquals(1f,previous,0f)
        assertEquals(0f,NotificationSpring.progress(Float.NaN),0f)
    }
}
