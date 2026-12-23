package com.fileapex.data.identity

import com.fileapex.data.settings.AppleSettingsKvStore
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.security.IdentityBinding
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AppleLocalIdentityTest {
    @Test fun theDeviceIdIsDerivedFromTheE2eeKeyAndStaysTheSame() {
        val first = loadLocalIdentity()
        assertEquals(IdentityBinding.deriveDeviceId(ClipboardE2ee.publicKeyBase64()), first.deviceId)
        assertEquals(first.deviceId, loadLocalIdentity().deviceId)
        assertTrue(first.deviceId.startsWith("fx-"))
    }

    @Test fun aRenameIsKeptReadableAndStoredSealed() {
        updateLocalDeviceName("  Kitchen Phone ")
        val identity = loadLocalIdentity()
        assertEquals("Kitchen Phone", identity.deviceName)
        assertTrue(identity.deviceNameReadable)
        val raw = AppleSettingsKvStore("com.fileapex.identity")
        assertTrue(raw.keys("").none { raw.getString(it, "").contains("Kitchen") }, "the device name is stored in plain text")
    }

    @Test fun anEmptyNameIsRefused() {
        assertFailsWith<IllegalArgumentException> { updateLocalDeviceName("   ") }
    }

    @Test fun rotatingTheKeyKeepsTheIdThroughTheKeptMarker() {
        val before = loadLocalIdentity().deviceId
        val oldKey = FileApexServices.settings.clipboard.privateKeyBase64()
        try {
            val newKey = ClipboardE2ee.rotateKey(before)
            assertTrue(newKey.isNotEmpty())
            assertEquals(before, loadLocalIdentity().deviceId)
        } finally {
            FileApexServices.settings.clipboard.setPrivateKeyBase64(oldKey)
        }
    }

    @Test fun peerLabelsRoundTripSealed() {
        val labels = listOf(PeerDeviceNameLabel("fx-peer", "Peer", "Mum's Laptop", 1234L))
        persistPeerDeviceNameLabels(labels)
        val stored = readPeerDeviceNameLabels()
        assertTrue(stored.readable)
        assertEquals(labels, stored.labels)
        val raw = AppleSettingsKvStore("com.fileapex.identity")
        assertTrue(raw.keys("").none { raw.getString(it, "").contains("Mum") }, "peer labels are stored in plain text")
        persistPeerDeviceNameLabels(emptyList())
    }
}
