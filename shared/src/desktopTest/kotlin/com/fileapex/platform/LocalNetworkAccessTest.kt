package com.fileapex.platform

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalNetworkAccessTest {
    private val policyDenied = -65570

    @AfterTest fun reset() = LocalNetworkAccess.report(0)

    @Test fun aRefusedRegistrationSaysTheOwnerSwitchedLocalNetworkOff() {
        LocalNetworkAccess.report(policyDenied)
        assertTrue(LocalNetworkAccess.denied.value)
    }

    @Test fun aRegistrationThatSucceedsAgainClearsTheMessage() {
        LocalNetworkAccess.report(policyDenied)
        LocalNetworkAccess.report(0)
        assertFalse(LocalNetworkAccess.denied.value)
    }

    @Test fun otherBonjourErrorsSayNothingAboutThePermission() {
        val nameConflict = -65548
        val defunctConnection = -65569
        LocalNetworkAccess.report(nameConflict)
        assertFalse(LocalNetworkAccess.denied.value)
        LocalNetworkAccess.report(policyDenied)
        LocalNetworkAccess.report(defunctConnection)
        assertTrue(LocalNetworkAccess.denied.value)
    }
}
