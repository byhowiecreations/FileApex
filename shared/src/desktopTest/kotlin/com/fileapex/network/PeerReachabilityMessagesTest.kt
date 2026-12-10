package com.fileapex.network

import com.fileapex.i18n.AppI18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PeerReachabilityMessagesTest {
    @Test
    fun aPeerOnABuildBeforePostQuantumOnlyIsToldToUpdate() {
        assertEquals(AppI18n.t("peer_update_required", "Old Mac"), PeerReachabilityMessages.peerOffline("Old Mac", "0.22.0"))
        assertEquals(AppI18n.t("peer_update_required", "Old Mac"), PeerReachabilityMessages.peerOffline("Old Mac", "v0.21.15"))
    }

    @Test
    fun aCurrentOrUnknownVersionKeepsThePlainOfflineMessage() {
        assertEquals(AppI18n.t("unable_to_reach_device"), PeerReachabilityMessages.peerOffline("Mac", "0.22.1"))
        assertEquals(AppI18n.t("unable_to_reach_device"), PeerReachabilityMessages.peerOffline("Mac", "0.23.0"))
        assertEquals(AppI18n.t("unable_to_reach_device"), PeerReachabilityMessages.peerOffline("Mac", ""))
        assertEquals(AppI18n.t("unable_to_reach_device"), PeerReachabilityMessages.peerOffline("Docker", "docker"))
    }

    @Test
    fun theUpdateMessageIsTranslated() {
        assertNotEquals("peer_update_required", AppI18n.t("peer_update_required", "X"))
    }
}
