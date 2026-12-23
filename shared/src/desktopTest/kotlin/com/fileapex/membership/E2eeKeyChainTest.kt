package com.fileapex.membership

import com.fileapex.security.crypto.JcaEcdsaP256Signer
import java.security.KeyPairGenerator
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class E2eeKeyChainTest {
    private class EcDev(val id: String) {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val signer = EcEventSigner(id, JcaEcdsaP256Signer(pair.private, pair.public))
        val pin get() = MembershipKeys.pin(signer.publicKey)
    }

    private val mac = EcDev("mac")
    private val phone = EcDev("phone")

    private fun x25519(n: Int) = Base64.getEncoder().encodeToString(ByteArray(32) { (n + it).toByte() })

    private suspend fun cluster(): MembershipChainLog = MembershipChainLog(InMemoryChainStore()).also {
        it.append(mac.signer, RecordKind.GENESIS, mac.id, mac.signer.publicKey, mac.pin, MembershipReason.PAIRED)
        it.append(mac.signer, RecordKind.ADMIT, phone.id, phone.signer.publicKey, phone.pin, MembershipReason.PAIRED)
    }

    private suspend fun MembershipChainLog.e2ee(by: EcDev, subject: String, key: String, reason: String = MembershipReason.E2EE_KEY) =
        append(by.signer, RecordKind.E2EE_KEY, subject, key, "", reason)

    private fun member(log: MembershipChainLog, id: String) = runBlocking { log.view().state.member(id)!! }

    @Test
    fun aMemberPublishesItsOwnE2eeKeyAndNothingElseChanges() = runBlocking {
        val log = cluster()
        val before = member(log, "phone")
        assertTrue(log.e2ee(phone, "phone", x25519(1)) is ChainVerdict.Accepted)
        val after = member(log, "phone")
        assertEquals(x25519(1), after.e2eeKey)
        assertEquals(before.key, after.key)
        assertEquals(before.tlsPin, after.tlsPin)
        assertTrue(after.active)
    }

    @Test
    fun aLaterRecordReplacesTheKeyAndTheSameKeyAgainIsRefused() = runBlocking {
        val log = cluster()
        log.e2ee(phone, "phone", x25519(1))
        assertTrue(log.e2ee(phone, "phone", x25519(2)) is ChainVerdict.Accepted)
        assertEquals(x25519(2), member(log, "phone").e2eeKey)
        assertTrue(log.e2ee(phone, "phone", x25519(2)) is ChainVerdict.Rejected)
    }

    @Test
    fun aMemberCannotSetAnotherMembersKey() = runBlocking {
        val log = cluster()
        assertTrue(log.e2ee(mac, "phone", x25519(3)) is ChainVerdict.Rejected)
        assertEquals("", member(log, "phone").e2eeKey)
    }

    @Test
    fun aKeyThatIsNotThirtyTwoBytesOfBase64IsRefused() = runBlocking {
        val log = cluster()
        assertTrue(log.e2ee(phone, "phone", "not base64!") is ChainVerdict.Rejected)
        assertTrue(log.e2ee(phone, "phone", Base64.getEncoder().encodeToString(ByteArray(31))) is ChainVerdict.Rejected)
        assertTrue(log.e2ee(phone, "phone", "") is ChainVerdict.Rejected)
    }

    @Test
    fun theRecordCarriesNoPinNoNextKeyHashAndItsOwnReason() = runBlocking {
        val log = cluster()
        assertTrue(log.e2ee(phone, "phone", x25519(4), reason = MembershipReason.TLS_PIN) is ChainVerdict.Rejected)
        val withPin = log.append(phone.signer, RecordKind.E2EE_KEY, "phone", x25519(4), "ab".repeat(32), MembershipReason.E2EE_KEY)
        assertTrue(withPin is ChainVerdict.Rejected)
        val withNext = log.append(phone.signer, RecordKind.E2EE_KEY, "phone", x25519(4), "", MembershipReason.E2EE_KEY, nextKeyHash = "cd".repeat(32))
        assertTrue(withNext is ChainVerdict.Rejected)
    }

    @Test
    fun aRemovedMemberCannotPublishAKey() = runBlocking {
        val log = cluster()
        log.append(mac.signer, RecordKind.REMOVE, "phone", phone.signer.publicKey, phone.pin, MembershipReason.USER_REMOVED)
        assertTrue(log.e2ee(phone, "phone", x25519(5)) is ChainVerdict.Rejected)
    }

    @Test
    fun aReAdmittedDeviceStartsWithoutTheOldE2eeKey() = runBlocking {
        val log = cluster()
        log.e2ee(phone, "phone", x25519(6))
        log.append(mac.signer, RecordKind.REMOVE, "phone", phone.signer.publicKey, phone.pin, MembershipReason.USER_REMOVED)
        val fresh = EcDev("phone")
        log.append(mac.signer, RecordKind.ADMIT, "phone", fresh.signer.publicKey, fresh.pin, MembershipReason.PAIRED)
        assertEquals("", member(log, "phone").e2eeKey)
    }

    @Test
    fun theChainKeyRotatingKeepsTheE2eeKey() = runBlocking {
        val log = cluster()
        log.e2ee(phone, "phone", x25519(7))
        val next = Ed25519EventSigner("phone", ByteArray(32) { it.toByte() })
        log.append(phone.signer, RecordKind.KEY_ROTATE, "phone", next.publicKey, "", MembershipReason.KEY_ROTATE, nextKeyHash = "ef".repeat(32))
        assertEquals(x25519(7), member(log, "phone").e2eeKey)
    }

    @Test
    fun theRecordUsesTheV2BytesAndAnyChangeToItsKeyChangesTheSignedBytes() {
        val a = ChainRecord(3, "p", RecordKind.E2EE_KEY, "x", "k", "x", x25519(8), "", MembershipReason.E2EE_KEY)
        val b = a.copy(subjectKey = x25519(9))
        assertTrue(String(a.canonicalBytes()).contains("fileapex-membership-chain-v2"))
        assertTrue(!a.canonicalBytes().contentEquals(b.canonicalBytes()))
    }

    @Test
    fun aColdReplayFromTheStoreGivesTheSameKeys() = runBlocking {
        val store = InMemoryChainStore()
        val log = MembershipChainLog(store)
        log.append(mac.signer, RecordKind.GENESIS, mac.id, mac.signer.publicKey, mac.pin, MembershipReason.PAIRED)
        log.append(mac.signer, RecordKind.ADMIT, phone.id, phone.signer.publicKey, phone.pin, MembershipReason.PAIRED)
        log.e2ee(phone, "phone", x25519(10))
        assertEquals(x25519(10), MembershipChainLog(store).view().state.member("phone")!!.e2eeKey)
    }
}
