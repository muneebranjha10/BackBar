package com.backbar.crystal.xposed.navbar

import org.junit.Assert.*
import org.junit.Test

class CredentialTransitionLabelTest {
    @Test fun onlyStandardNativeModesHaveLabels() {
        assertEquals("Use passcode",CredentialTransitionLabel.fromMode("PIN"))
        assertEquals("Use pattern",CredentialTransitionLabel.fromMode("Pattern"))
        assertEquals("Use password",CredentialTransitionLabel.fromMode("Password"))
        assertNull(CredentialTransitionLabel.fromMode("None"))
        assertNull(CredentialTransitionLabel.fromMode("SimPin"))
        assertNull(CredentialTransitionLabel.fromMode("KNOXGUARD"))
        assertNull(CredentialTransitionLabel.fromMode(null))
    }
}
