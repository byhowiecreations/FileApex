package com.fileapex.domain.clipboard

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class E2eeKeyRotatorTest {
    private val events = mutableListOf<String>()
    private val first = ClipboardCrypto.generateKeyPair()
    private var storedPrivate = Base64.getEncoder().encodeToString(first.privateKey)
    private var keepFails = false
    private var writeFails = false
    private var keptFor: Pair<String, String>? = null

    private val rotator = E2eeKeyRotator(
        writePrivate = { events += "write"; if (writeFails) error("vault locked"); storedPrivate = it },
        keepIdentity = { id, key -> events += "keep"; if (keepFails) error("prefs"); keptFor = id to key }
    )

    @Test
    fun theIdIsKeptBeforeTheNewKeyReplacesTheOldOne() {
        val published = rotator.rotate("fx-abc")
        assertEquals(listOf("keep", "write"), events)
        assertEquals("fx-abc" to published, keptFor)
    }

    @Test
    fun theOldPrivateKeyIsGoneAndThePublishedKeyBelongsToTheStoredOne() {
        val before = Base64.getEncoder().encodeToString(ClipboardCrypto.publicKeyFromPrivate(first.privateKey))
        val published = rotator.rotate("fx-abc")
        val stored = Base64.getDecoder().decode(storedPrivate)
        assertNotEquals(Base64.getEncoder().encodeToString(first.privateKey), storedPrivate)
        assertEquals(published, Base64.getEncoder().encodeToString(ClipboardCrypto.publicKeyFromPrivate(stored)))
        assertNotEquals(before, published)
        assertEquals(32, Base64.getDecoder().decode(published).size)
    }

    @Test
    fun whenTheMarkerCannotBeSavedTheOldKeyStaysAndNothingIsWritten() {
        val old = storedPrivate
        keepFails = true
        try {
            rotator.rotate("fx-abc")
            fail("must fail")
        } catch (_: IllegalStateException) {
        }
        assertEquals(old, storedPrivate)
        assertTrue("write" !in events)
    }

    @Test
    fun whenTheKeyCannotBeWrittenTheFailureReachesTheCaller() {
        writeFails = true
        try {
            rotator.rotate("fx-abc")
            fail("must fail")
        } catch (e: IllegalStateException) {
            assertEquals("vault locked", e.message)
        }
    }

    @Test
    fun aPeerReadsTheRotatedDeviceOnlyWithTheNewPublicKeyAndTheOldOneNoLongerWorks() {
        val peer = ClipboardCrypto.generateKeyPair()
        val salt = ClipboardCrypto.pairSalt("fx-abc", "peer")
        val oldPublic = ClipboardCrypto.publicKeyFromPrivate(first.privateKey)
        val sealedBefore = ClipboardCrypto.encrypt("hello".toByteArray(), peer.privateKey, oldPublic, salt)

        val newPublic = Base64.getDecoder().decode(rotator.rotate("fx-abc"))
        val newPrivate = Base64.getDecoder().decode(storedPrivate)
        val peerPublic = ClipboardCrypto.publicKeyFromPrivate(peer.privateKey)

        assertEquals("hello", String(ClipboardCrypto.decrypt(sealedBefore, first.privateKey, ClipboardCrypto.publicKeyFromPrivate(peer.privateKey), salt)))
        val oldKeyFails = runCatching { ClipboardCrypto.decrypt(sealedBefore, newPrivate, peerPublic, salt) }.isFailure
        assertTrue("a message sealed to the old key cannot be read with the new private key", oldKeyFails)

        val sealedAfter = ClipboardCrypto.encrypt("again".toByteArray(), peer.privateKey, newPublic, salt)
        assertEquals("again", String(ClipboardCrypto.decrypt(sealedAfter, newPrivate, peerPublic, salt)))
        assertNotEquals(Base64.getEncoder().encodeToString(first.privateKey), storedPrivate)
    }
}
