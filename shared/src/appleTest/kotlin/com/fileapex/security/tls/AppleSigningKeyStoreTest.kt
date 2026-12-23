package com.fileapex.security.tls

import com.fileapex.membership.KeyAlgorithm
import com.fileapex.membership.MembershipKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AppleSigningKeyStoreTest {
    private class MemoryBlob : KeychainBlob {
        var bytes: ByteArray? = null
        override fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes }
        override fun delete() { bytes = null }
    }

    private val blob = MemoryBlob()
    private fun store() = AppleSigningKeyStore(blob)
    private fun keyOf(s: AppleSigningKeyStore) = s.signer("ios").publicKey

    @Test fun aNewDeviceStartsWithAP256KeyThatPersists() {
        val first = keyOf(store())
        assertEquals(KeyAlgorithm.EC_P256, MembershipKeys.algorithmOf(first))
        assertEquals(first, keyOf(store()))
    }

    @Test fun theSignerSignsMessagesTheKeyVerifies() {
        val signer = store().signer("ios")
        val bytes = "record".encodeToByteArray()
        assertTrue(MembershipKeys.verify(signer.publicKey, bytes, signer.sign(bytes)))
    }

    @Test fun theNextKeyIsMadeOnceIsEd25519AndItsHashIsStable() {
        val s = store()
        val hash = s.nextKeyHash()
        assertEquals(64, hash.length)
        assertEquals(hash, store().nextKeyHash())
        val staged = s.stageRotation()
        assertEquals(KeyAlgorithm.ED25519, MembershipKeys.algorithmOf(staged.newPublicKey))
        assertEquals(hash, MembershipKeys.pin(staged.newPublicKey))
        assertNotEquals(keyOf(s), staged.newPublicKey)
    }

    @Test fun completingARotationMakesTheNextKeyCurrentAndStagesAFreshOne() {
        val s = store()
        val before = keyOf(s)
        val staged = s.stageRotation()
        s.completeRotation()
        assertEquals(staged.newPublicKey, keyOf(s))
        assertNotEquals(before, keyOf(s))
        val reopened = store()
        assertEquals(staged.newPublicKey, keyOf(reopened))
        assertEquals(staged.afterHash, reopened.nextKeyHash())
        val bytes = "after".encodeToByteArray()
        val signer = reopened.signer("ios")
        assertTrue(MembershipKeys.verify(signer.publicKey, bytes, signer.sign(bytes)))
    }

    @Test fun aRotationThatStoppedIsFinishedOnlyWhenTheChainShowsTheNewKey() {
        val s = store()
        val old = keyOf(s)
        val staged = s.stageRotation()
        val restarted = store()
        assertEquals(old, keyOf(restarted))
        assertEquals(staged.afterHash, restarted.stageRotation().afterHash)
        restarted.reconcile("someone-else")
        assertEquals(old, keyOf(restarted))
        restarted.reconcile(staged.newPublicKey)
        assertEquals(staged.newPublicKey, keyOf(restarted))
        restarted.reconcile(staged.newPublicKey)
        assertEquals(staged.newPublicKey, keyOf(restarted))
    }

    @Test fun rejoiningAfterARemovalGivesANewKeyAndDropsTheRotationState() {
        val s = store()
        val old = keyOf(s)
        s.stageRotation()
        s.replaceForRejoin()
        assertNotEquals(old, keyOf(s))
        assertEquals(KeyAlgorithm.EC_P256, MembershipKeys.algorithmOf(keyOf(store())))
    }

    @Test fun aDamagedBlobIsNeverReplacedSilently() {
        keyOf(store())
        val saved = blob.bytes!!
        blob.bytes = saved.copyOf(saved.size - 5)
        assertFailsWith<TlsIdentityUnavailableException> { store().signer("ios") }
        assertTrue(blob.bytes!!.contentEquals(saved.copyOf(saved.size - 5)))
        blob.bytes = ByteArray(12) { 7 }
        assertFailsWith<TlsIdentityUnavailableException> { store().signer("ios") }
    }
}
