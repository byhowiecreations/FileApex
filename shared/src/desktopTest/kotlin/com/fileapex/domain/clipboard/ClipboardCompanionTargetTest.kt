package com.fileapex.domain.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardCompanionTargetTest {
    private val paired = listOf("fx-aaa", "fx-bbb")

    @Test
    fun specificModeWithNoPickedDevicesSendsToTheCompanion() {
        val ids = ClipboardSharePolicy.resolveTargetIds(
            mode = ClipboardShareMode.SPECIFIC,
            pairedDeviceIds = paired,
            selectedDeviceIds = emptySet(),
            companionDeviceId = "fx-bbb"
        )
        assertEquals(setOf("fx-bbb"), ids)
    }

    @Test
    fun pickedDevicesStillWinOverTheCompanion() {
        val ids = ClipboardSharePolicy.resolveTargetIds(
            mode = ClipboardShareMode.SPECIFIC,
            pairedDeviceIds = paired,
            selectedDeviceIds = setOf("fx-aaa"),
            companionDeviceId = "fx-bbb"
        )
        assertEquals(setOf("fx-aaa"), ids)
    }

    @Test
    fun aCompanionThatIsNotPairedIsNotUsed() {
        val ids = ClipboardSharePolicy.resolveTargetIds(
            mode = ClipboardShareMode.SPECIFIC,
            pairedDeviceIds = paired,
            selectedDeviceIds = emptySet(),
            companionDeviceId = "fx-gone"
        )
        assertEquals(emptySet<String>(), ids)
    }

    @Test
    fun theCompanionIsTheDefaultAndOldPicksDoNotCount() {
        assertEquals(ClipboardShareMode.COMPANION, ClipboardShareMode.fromStorage(""))
        assertEquals("a choice never made before this version", ClipboardShareMode.COMPANION, ClipboardShareMode.fromStorage("UNSET"))
        assertEquals(
            setOf("fx-aaa"),
            ClipboardSharePolicy.resolveTargetIds(ClipboardShareMode.COMPANION, paired, setOf("fx-bbb"), companionDeviceId = "fx-aaa")
        )
        assertEquals(
            emptySet<String>(),
            ClipboardSharePolicy.resolveTargetIds(ClipboardShareMode.COMPANION, paired, setOf("fx-bbb"))
        )
    }

    /** A phone sends copies to computers only, and must not pick another one for a companion that is a phone. */
    @Test
    fun aCompanionThatCannotGetTheCopyIsNotReplaced() {
        val peers = listOf(ClipboardSharePolicy.PeerRef("fx-aaa", isDesktop = true), ClipboardSharePolicy.PeerRef("fx-bbb", isDesktop = false))
        assertEquals(
            emptySet<String>(),
            ClipboardSharePolicy.resolveBroadcastTargets(ClipboardShareMode.COMPANION, peers, emptySet(), desktopPeersOnly = true, companionDeviceId = "fx-bbb")
        )
    }

    @Test
    fun allDevicesIgnoresTheCompanion() {
        assertEquals(
            paired.toSet(),
            ClipboardSharePolicy.resolveTargetIds(ClipboardShareMode.ALL, paired, emptySet(), companionDeviceId = "fx-aaa")
        )
    }
}
