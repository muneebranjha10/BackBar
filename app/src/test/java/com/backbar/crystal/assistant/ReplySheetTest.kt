package com.backbar.crystal.assistant

import org.junit.Assert.*
import org.junit.Test

class ReplySheetTest {
    @Test fun motionReversesFromCurrentHeight() {
        val sheet = ReplySheet()
        sheet.set(true,100)
        val middle = sheet.progress(220)
        assertTrue(middle in .3f.. .7f)
        sheet.set(true,220)
        sheet.set(false,220)
        assertEquals(middle,sheet.progress(220),0f)
        assertEquals(0f,sheet.progress(670),0f)
    }
    @Test fun reducedMotionDoesNotLeavePartialBar() {
        val sheet = ReplySheet()
        sheet.set(true,20,false)
        assertEquals(1f,ReplySheet.barReveal(sheet.progress(20)),0f)
        sheet.set(false,20,false)
        assertEquals(0f,ReplySheet.barReveal(sheet.progress(20)),0f)
    }
    @Test fun viewportFitsBothOrientationsAndStopsBeforeInput() {
        for (available in listOf(450,1650)) {
            val sheet = ReplySheet()
            sheet.set(true,0)
            for (ms in 0L..450L step 5) {
                val h = ReplySheet.extent(720,available,sheet.progress(ms))
                assertTrue(h in minOf(720,available)..maxOf(720,available))
                assertEquals(2200-h,ReplyViewport.offset(2200,2200,h))
            }
            assertEquals(available,ReplySheet.extent(720,available,sheet.progress(450)))
        }
    }
}
