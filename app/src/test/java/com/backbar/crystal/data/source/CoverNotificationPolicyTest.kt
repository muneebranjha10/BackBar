package com.backbar.crystal.data.source

import com.backbar.crystal.data.source.CoverNotificationPolicy.Preview
import org.junit.Assert.*
import org.junit.Test

class CoverNotificationPolicyTest {
    private fun policy(visibility: Int = 1, override: Int = -1000, alternate: Boolean = false,
                       own: Boolean = true, clearable: Boolean = true, summary: Boolean = false,
                       suppressed: Boolean = false) =
        CoverNotificationPolicy.preview(own, clearable, summary, suppressed, visibility, override, alternate)

    @Test fun secretIsOmittedEvenWithAnAlternative() {
        assertEquals(Preview.OMIT, policy(-1, 1, true))
        assertEquals(Preview.OMIT, policy(1, -1, true))
    }

    @Test fun privateTextNeverLeavesTheApp() {
        assertEquals(Preview.APP_ONLY, policy(0))
        assertEquals(Preview.APP_ONLY, policy(0, 1))
        assertEquals(Preview.APP_ONLY, policy(1, 0))
        assertEquals(Preview.PUBLIC_VERSION, policy(0, 1, true))
        assertEquals(Preview.PUBLIC_VERSION, policy(1, 0, true))
    }

    @Test fun onlyRecognizedPublicSettingsPermitTheOriginalText() {
        assertEquals(Preview.PUBLIC, policy())
        assertEquals(Preview.PUBLIC, policy(1, 1))
        assertEquals(Preview.APP_ONLY, policy(77))
        assertEquals(Preview.APP_ONLY, policy(1, 77))
    }

    @Test fun skipsOtherUsersAndNonActionableRows() {
        assertEquals(Preview.OMIT, policy(own = false))
        assertEquals(Preview.OMIT, policy(clearable = false))
        assertEquals(Preview.OMIT, policy(summary = true))
        assertEquals(Preview.OMIT, policy(suppressed = true))
    }

    @Test fun singleLinePlainTextHasSizeLimits() {
        assertEquals("", CoverNotificationPolicy.text(null))
        assertEquals("Hi there", CoverNotificationPolicy.text("  Hi\n\r\u202Ethere\u2069 "))
        assertEquals("abc", CoverNotificationPolicy.text(StringBuilder("abcdef"), 3))
        assertEquals(120, CoverNotificationPolicy.text("x".repeat(5000)).length)
    }
}
