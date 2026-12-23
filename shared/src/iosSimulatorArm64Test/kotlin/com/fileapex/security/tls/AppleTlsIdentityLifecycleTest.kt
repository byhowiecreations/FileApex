@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.security.crypto.toByteArray
import kotlinx.cinterop.ExperimentalForeignApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real Keychain: the identity and its rotation proof live there, so these run on the simulator only. */
class AppleTlsIdentityLifecycleTest {
    private class MemoryBlob : KeychainBlob {
        var bytes: ByteArray? = null
        override fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes }
        override fun delete() { bytes = null }
    }

    private val label = "lifecycle-test"
    private val marker = MemoryBlob()
    private var now = com.fileapex.platform.currentTimeMillis()
    private fun store(validityDays: Int = 730) = AppleTlsIdentityStore(label, marker, { now }, validityDays)
    private fun pinOf(store: AppleTlsIdentityStore) = TlsPinFormat.ofSpki(store.getOrCreate().spki.toByteArray())

    @AfterTest fun clean() { store().delete() }

    @Test fun theIdentityIsCreatedOnceAndKeepsItsPin() {
        store().delete()
        val first = pinOf(store())
        assertEquals(first, pinOf(store()))
    }

    @Test fun anIdentityNearExpiryIsReissuedUnderTheSameKey() {
        store().delete()
        val short = store(validityDays = 10)
        val pin = pinOf(short)
        val before = short.getOrCreate().notAfterEpochMs
        assertTrue(before - now < 30L * 86_400_000)
        val renewed = store().getOrCreate()
        assertEquals(pin, TlsPinFormat.ofSpki(renewed.spki.toByteArray()))
        assertTrue(renewed.notAfterEpochMs - now > 600L * 86_400_000)
    }

    @Test fun regeneratingGivesANewPinAndAProofTheOldKeySigned() {
        store().delete()
        val s = store()
        val oldPin = pinOf(s)
        val newPin = TlsPinFormat.ofSpki(s.regenerate().spki.toByteArray())
        assertNotEquals(oldPin, newPin)
        val proof = assertNotNull(s.currentRotationProof())
        assertTrue(TlsRotation.verify(proof, setOf(oldPin), newPin, now))
        assertFalse(TlsRotation.verify(proof, setOf("0".repeat(64)), newPin, now))
    }

    @Test fun theProofExpiresAfterNinetyDaysAndOnlyNamesTheCurrentKey() {
        store().delete()
        val s = store()
        pinOf(s)
        s.regenerate()
        assertNotNull(s.currentRotationProof())
        now += TlsRotation.MAX_AGE_MS + 1
        assertNull(s.currentRotationProof())
        now -= TlsRotation.MAX_AGE_MS + 1
        s.regenerate()
        val second = assertNotNull(s.currentRotationProof())
        assertEquals(pinOf(s), second.newPin)
    }

    @Test fun rejoiningAfterARemovalGivesANewKeyAndNoProof() {
        store().delete()
        val s = store()
        val oldPin = pinOf(s)
        s.regenerate()
        assertNotNull(s.currentRotationProof())
        val replaced = TlsPinFormat.ofSpki(s.replaceForRejoin().spki.toByteArray())
        assertNotEquals(oldPin, replaced)
        assertNull(s.currentRotationProof())
    }

    @Test fun deletingRemovesTheKeyAndTheMarker() {
        val s = store()
        s.regenerate()
        val pin = pinOf(s)
        assertTrue(s.delete())
        assertNull(marker.read())
        assertNotEquals(pin, pinOf(store()))
    }
}
