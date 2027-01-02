package com.fileapex.cloud

object GoogleLinkRestorePolicy {
    fun shouldProbeRestoreKey(linkedFlag: Boolean, alreadyProbedThisInstall: Boolean): Boolean =
        linkedFlag && !alreadyProbedThisInstall

    fun shouldClearLinkedFlag(
        linkedFlag: Boolean,
        hasFirebaseSession: Boolean,
        restoredIdToken: Boolean
    ): Boolean = linkedFlag && !hasFirebaseSession && !restoredIdToken

    /** A share closes its screen again at once, which would cancel the account question; it waits for the next normal open. */
    fun asksAfterReinstall(restorePending: Boolean, openedToShare: Boolean): Boolean = restorePending && !openedToShare
}
