package com.fileapex.domain.clipboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** A received link opens by itself only when the sender shared it on purpose. */
class ClipboardLinkOpeningTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun aSharedLinkOpensAndACopiedOneDoesNot() {
        listOf(true, false).forEach { sharesOwnClipboard ->
            assertTrue(ClipboardSharePolicy.opensReceivedLink(sharedOnPurpose = true, sharesOwnClipboard))
            assertFalse(ClipboardSharePolicy.opensReceivedLink(sharedOnPurpose = false, sharesOwnClipboard))
        }
    }

    /** Versions before 0.24.6 do not say. Whoever turned sharing on is used to links opening; nobody else is surprised. */
    @Test
    fun anOlderSenderOpensLinksOnlyWhereSharingWasTurnedOn() {
        assertTrue(ClipboardSharePolicy.opensReceivedLink(sharedOnPurpose = null, sharesOwnClipboard = true))
        assertFalse(ClipboardSharePolicy.opensReceivedLink(sharedOnPurpose = null, sharesOwnClipboard = false))
    }

    @Test
    fun aRequestFromAnOlderSenderStillDecodes() {
        val old = """{"senderDeviceId":"fx-a","senderDeviceName":"Phone","senderPublicKey":"k","ciphertext":"c","capturedAtEpochMs":1,"text":""}"""
        assertNull(json.decodeFromString(ClipboardSendRequest.serializer(), old).sharedOnPurpose)
        val new = ClipboardSendRequest(senderDeviceId = "fx-a", senderDeviceName = "Phone", sharedOnPurpose = true)
        assertEquals(new, json.decodeFromString(ClipboardSendRequest.serializer(), json.encodeToString(ClipboardSendRequest.serializer(), new)))
    }
}
