package com.fileapex.membership

import com.fileapex.security.crypto.JcaEcdsaP256Signer
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.SecureRandom
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRotationChainTest {
    private class EcDev(val id: String) {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val signer = EcEventSigner(id, JcaEcdsaP256Signer(pair.private, pair.public))
        val pin get() = MembershipKeys.pin(signer.publicKey)
    }

    private fun edSigner(id: String): Ed25519EventSigner = Ed25519EventSigner(id, ByteArray(32).also(SecureRandom()::nextBytes))

    private val mac = EcDev("mac")
    private val phone = EcDev("phone")

    private suspend fun cluster(): MembershipChainLog = MembershipChainLog(InMemoryChainStore()).also {
        it.append(mac.signer, RecordKind.GENESIS, mac.id, mac.signer.publicKey, mac.pin, MembershipReason.PAIRED)
        it.append(mac.signer, RecordKind.ADMIT, phone.id, phone.signer.publicKey, phone.pin, MembershipReason.PAIRED)
    }

    private suspend fun MembershipChainLog.commit(signer: EventSigner, next: EventSigner) =
        append(signer, RecordKind.KEY_COMMIT, signer.deviceId, "", "", MembershipReason.KEY_COMMIT, nextKeyHash = MembershipKeys.pin(next.publicKey))

    private suspend fun MembershipChainLog.rotate(signer: EventSigner, to: EventSigner, after: EventSigner) =
        append(signer, RecordKind.KEY_ROTATE, signer.deviceId, to.publicKey, "", MembershipReason.KEY_ROTATE, nextKeyHash = MembershipKeys.pin(after.publicKey))

    private fun member(log: MembershipChainLog, id: String) = runBlocking { log.view().state.member(id)!! }

    @Test
    fun anEd25519KeySignsAndItsRecordsVerify() = runBlocking {
        val log = cluster()
        val next = edSigner("phone")
        log.commit(phone.signer, next)
        val verdict = log.rotate(phone.signer, next, edSigner("phone"))
        assertTrue(verdict is ChainVerdict.Accepted)
        val ed = log.view().canonical.last()
        assertTrue(ChainRecords.verify(ed))
        val admitted = log.append(next, RecordKind.TLS_PIN, phone.id, next.publicKey, "ab".repeat(32), MembershipReason.TLS_PIN)
        assertTrue("a record signed by the new Ed25519 key holds", admitted is ChainVerdict.Accepted)
        assertTrue(ChainRecords.verify(log.view().canonical.last()))
    }

    @Test
    fun aForgedEd25519SignatureIsRefused() = runBlocking {
        val log = cluster()
        val next = edSigner("phone")
        log.commit(phone.signer, next)
        log.rotate(phone.signer, next, edSigner("phone"))
        val real = log.view().canonical.last()
        val forged = real.copy(signature = real.signature.reversed())
        assertFalse(ChainRecords.verify(forged))
    }

    @Test
    fun theCommitmentIsSetOnceAndNeverReplacedByAKeyHolder() = runBlocking {
        val log = cluster()
        val next = edSigner("phone")
        assertTrue(log.commit(phone.signer, next) is ChainVerdict.Accepted)
        assertEquals(MembershipKeys.pin(next.publicKey), member(log, "phone").nextKeyHash)
        val thief = edSigner("thief")
        assertTrue("a second commitment is refused", log.commit(phone.signer, thief) is ChainVerdict.Rejected)
        assertEquals(MembershipKeys.pin(next.publicKey), member(log, "phone").nextKeyHash)
    }

    @Test
    fun aRotationMustRevealTheCommittedKey() = runBlocking {
        val log = cluster()
        val committed = edSigner("phone")
        log.commit(phone.signer, committed)
        val thief = edSigner("phone")
        val refused = log.rotate(phone.signer, thief, edSigner("phone"))
        assertTrue("a key the current key holder never committed is refused", refused is ChainVerdict.Rejected)
        assertEquals(phone.signer.publicKey, member(log, "phone").key)
        val accepted = log.rotate(phone.signer, committed, edSigner("phone"))
        assertTrue(accepted is ChainVerdict.Accepted)
        assertEquals(committed.publicKey, member(log, "phone").key)
    }

    @Test
    fun aRotationCommitsTheNextKeyAndTheOldKeyStopsWorking() = runBlocking {
        val log = cluster()
        val second = edSigner("phone")
        val third = edSigner("phone")
        log.commit(phone.signer, second)
        log.rotate(phone.signer, second, third)
        assertEquals(MembershipKeys.pin(third.publicKey), member(log, "phone").nextKeyHash)
        val old = log.append(phone.signer, RecordKind.TLS_PIN, phone.id, phone.signer.publicKey, "cd".repeat(32), MembershipReason.TLS_PIN)
        assertTrue("the retired key signs nothing more", old is ChainVerdict.Rejected)
        assertTrue(log.rotate(second, third, edSigner("phone")) is ChainVerdict.Accepted)
        assertEquals(third.publicKey, member(log, "phone").key)
    }

    @Test
    fun aRotationWithoutAnEarlierCommitmentIsAllowedOnceAndCommitsTheNextKey() = runBlocking {
        val log = cluster()
        val second = edSigner("phone")
        val third = edSigner("phone")
        assertTrue(log.rotate(phone.signer, second, third) is ChainVerdict.Accepted)
        assertEquals(MembershipKeys.pin(third.publicKey), member(log, "phone").nextKeyHash)
        assertTrue("from now on a key that was not committed is refused", log.rotate(second, edSigner("phone"), edSigner("phone")) is ChainVerdict.Rejected)
    }

    @Test
    fun aMemberRotatesOnlyItself() = runBlocking {
        val log = cluster()
        val next = edSigner("phone")
        val verdict = log.append(mac.signer, RecordKind.KEY_ROTATE, phone.id, next.publicKey, "", MembershipReason.KEY_ROTATE, nextKeyHash = MembershipKeys.pin(edSigner("x").publicKey))
        assertTrue(verdict is ChainVerdict.Rejected)
    }

    @Test
    fun aRotationNeedsAWellFormedNextKeyHashAndARealKey() = runBlocking {
        val log = cluster()
        val next = edSigner("phone")
        assertTrue(log.append(phone.signer, RecordKind.KEY_ROTATE, phone.id, next.publicKey, "", MembershipReason.KEY_ROTATE, nextKeyHash = "") is ChainVerdict.Rejected)
        assertTrue(log.append(phone.signer, RecordKind.KEY_ROTATE, phone.id, "not-a-key", "", MembershipReason.KEY_ROTATE, nextKeyHash = "ab".repeat(32)) is ChainVerdict.Rejected)
    }

    @Test
    fun aRemovedMemberCannotRotateOrCommit() = runBlocking {
        val log = cluster()
        log.append(mac.signer, RecordKind.REMOVE, phone.id, phone.signer.publicKey, phone.pin, MembershipReason.USER_REMOVED)
        val next = edSigner("phone")
        assertTrue(log.commit(phone.signer, next) is ChainVerdict.Rejected)
        assertTrue(log.rotate(phone.signer, next, edSigner("phone")) is ChainVerdict.Rejected)
    }

    @Test
    fun aDeviceThatWasOfflineForSeveralRotationsAppliesThemInOrder() = runBlocking {
        val log = cluster()
        val k2 = edSigner("phone")
        val k3 = edSigner("phone")
        val k4 = edSigner("phone")
        log.commit(phone.signer, k2)
        log.rotate(phone.signer, k2, k3)
        log.rotate(k2, k3, k4)
        val records = log.view().canonical
        val late = MembershipChainLog(InMemoryChainStore())
        late.ingest(records.shuffled())
        assertEquals(k3.publicKey, late.view().state.member("phone")!!.key)
        assertEquals(MembershipKeys.pin(k4.publicKey), late.view().state.member("phone")!!.nextKeyHash)
        assertEquals(records.size, late.view().canonical.size)
    }

    @Test
    fun aReplayedRotationRecordDoesNotApplyTwice() = runBlocking {
        val log = cluster()
        val k2 = edSigner("phone")
        log.commit(phone.signer, k2)
        log.rotate(phone.signer, k2, edSigner("phone"))
        val rotation = log.view().canonical.last()
        val state = log.view().state
        assertTrue(MembershipChain.apply(state, rotation) is ChainVerdict.Rejected)
    }

    @Test
    fun recordsOfTheOldKindsKeepTheirV1BytesAndHashes() {
        val record = ChainRecord(2, "p".repeat(64), RecordKind.ADMIT, "mac", "ak", "phone", "sk", "pin", MembershipReason.PAIRED)
        val expected = ByteArrayOutputStream().also { out ->
            fun put(text: String) {
                val bytes = text.toByteArray(Charsets.UTF_8)
                out.write(ByteBuffer.allocate(4).putInt(bytes.size).array())
                out.write(bytes)
            }
            put("fileapex-membership-chain-v1")
            put("2")
            listOf("p".repeat(64), "ADMIT", "mac", "ak", "phone", "sk", "pin", MembershipReason.PAIRED).forEach(::put)
        }.toByteArray()
        assertTrue(expected.contentEquals(record.canonicalBytes()))
    }

    @Test
    fun theNewKindsSignTheNextKeyHashUnderTheV2Domain() {
        val a = ChainRecord(3, "p", RecordKind.KEY_ROTATE, "x", "k", "x", "n", "", MembershipReason.KEY_ROTATE, nextKeyHash = "aa".repeat(32))
        val b = a.copy(nextKeyHash = "bb".repeat(32))
        assertFalse("the next key hash is part of what is signed", a.canonicalBytes().contentEquals(b.canonicalBytes()))
        assertTrue(a.canonicalBytes().decodeToString().contains("fileapex-membership-chain-v2"))
    }
}
