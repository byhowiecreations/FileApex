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
    fun otherModesIgnoreTheCompanion() {
        assertEquals(
            emptySet<String>(),
            ClipboardSharePolicy.resolveTargetIds(ClipboardShareMode.UNSET, paired, emptySet(), companionDeviceId = "fx-aaa")
        )
        assertEquals(
            paired.toSet(),
            ClipboardSharePolicy.resolveTargetIds(ClipboardShareMode.ALL, paired, emptySet(), companionDeviceId = "fx-aaa")
        )
    }
}
