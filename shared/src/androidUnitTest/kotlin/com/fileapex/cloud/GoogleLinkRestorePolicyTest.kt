package com.fileapex.cloud

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleLinkRestorePolicyTest {

    @Test
    fun probesOnlyWhenLinkedAndNotYetProbed() {
        assertTrue(
            GoogleLinkRestorePolicy.shouldProbeRestoreKey(
                linkedFlag = true,
                alreadyProbedThisInstall = false
            )
        )
        assertFalse(
            GoogleLinkRestorePolicy.shouldProbeRestoreKey(
                linkedFlag = true,
                alreadyProbedThisInstall = true
            )
        )
        assertFalse(
            GoogleLinkRestorePolicy.shouldProbeRestoreKey(
                linkedFlag = false,
                alreadyProbedThisInstall = false
            )
        )
        assertFalse(
            GoogleLinkRestorePolicy.shouldProbeRestoreKey(
                linkedFlag = false,
                alreadyProbedThisInstall = true
            )
        )
    }

    @Test
    fun clearsStaleLinkedFlagWithoutSessionOrRestoreKey() {
        assertTrue(
            GoogleLinkRestorePolicy.shouldClearLinkedFlag(
                linkedFlag = true,
                hasFirebaseSession = false,
                restoredIdToken = false
            )
        )
        assertFalse(
            GoogleLinkRestorePolicy.shouldClearLinkedFlag(
                linkedFlag = true,
                hasFirebaseSession = true,
                restoredIdToken = false
            )
        )
        assertFalse(
            GoogleLinkRestorePolicy.shouldClearLinkedFlag(
                linkedFlag = true,
                hasFirebaseSession = false,
                restoredIdToken = true
            )
        )
        assertFalse(
            GoogleLinkRestorePolicy.shouldClearLinkedFlag(
                linkedFlag = false,
                hasFirebaseSession = false,
                restoredIdToken = false
            )
        )
    }

    @Test
    fun theQuestionAfterAReinstallWaitsWhenTheAppWasOpenedOnlyToShare() {
        assertFalse(GoogleLinkRestorePolicy.asksAfterReinstall(restorePending = true, openedToShare = true))
        assertTrue(GoogleLinkRestorePolicy.asksAfterReinstall(restorePending = true, openedToShare = false))
        assertFalse(GoogleLinkRestorePolicy.asksAfterReinstall(restorePending = false, openedToShare = false))
    }
}
