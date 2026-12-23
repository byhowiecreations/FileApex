package com.fileapex.data.bulletin

import com.fileapex.security.crypto.JcaEcdsaP256Signer
import com.fileapex.membership.ChainKeyHistory
import com.fileapex.membership.ChainRecord
import com.fileapex.membership.EcEventSigner
import com.fileapex.membership.EventSigner
import com.fileapex.membership.MembershipKeys
import com.fileapex.membership.RecordKind
import java.security.KeyPairGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinItemSigningTest {
    private val json = Json { encodeDefaults = true }

    private fun signer(id: String): EventSigner {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        return EcEventSigner(id, JcaEcdsaP256Signer(pair.private, pair.public))
    }

    private class FakeSignatures : BulletinSignatureDao {
        val rows = HashMap<String, BulletinSignatureEntity>()
        override suspend fun get(payloadType: Int, payloadId: String) = rows["$payloadType/$payloadId"]
        override suspend fun put(row: BulletinSignatureEntity) { rows["${row.payloadType}/${row.payloadId}"] = row }
    }

    private val message = BulletinMessagePayload("m1", "alice", "Alice", "hello", 0, 1234L)
    private fun messageItem(payload: BulletinMessagePayload = message) =
        BulletinSyncItem(BulletinPayloadType.MESSAGE, payload.id, json.encodeToString(payload))
    private val flagItem = BulletinSyncItem(BulletinPayloadType.FLAG, "m1:locked", json.encodeToString(BulletinFlagPayload("m1", "locked", true, 9L, "alice")))
    private val checklistItem = BulletinSyncItem(
        BulletinPayloadType.CHECKLIST_ITEM, "i1",
        json.encodeToString(BulletinChecklistItemPayload("i1", "m1", "milk", false, false, 1L, 5L, "alice"))
    )
    private val tombstoneItem = BulletinSyncItem(BulletinPayloadType.TOMBSTONE, "m1", json.encodeToString(BulletinTombstonePayload("m1", 77L, "alice")))

    private fun signing(
        self: EventSigner?,
        history: Map<String, Set<String>> = emptyMap(),
        versions: Map<String, Int> = emptyMap(),
        dao: BulletinSignatureDao = FakeSignatures()
    ) = BulletinItemSigning({ self }, dao, { history[it].orEmpty() }, { versions[it] }, json)

    @Test
    fun everyKindOfItemAuthoredHereIsSignedAndVerifiesElsewhere() = runBlocking {
        val alice = signer("alice")
        val sender = signing(alice)
        val receiver = signing(null, history = mapOf("alice" to setOf(alice.publicKey)))
        for (item in listOf(messageItem(), flagItem, checklistItem, tombstoneItem)) {
            val signed = sender.attach(item)
            assertEquals("alice", signed.signer)
            assertTrue(signed.signature.isNotEmpty())
            assertEquals(BulletinItemSigning.Verdict.Accept, receiver.check(signed))
        }
    }

    @Test
    fun aRelayedItemKeepsTheAuthorsSignature() = runBlocking {
        val alice = signer("alice")
        val bobDao = FakeSignatures()
        val signed = signing(alice).attach(messageItem())
        val bob = signing(signer("bob"), history = mapOf("alice" to setOf(alice.publicKey)), dao = bobDao)
        assertEquals(BulletinItemSigning.Verdict.Accept, bob.check(signed))
        bob.remember(signed)
        val relayed = bob.attach(messageItem())
        assertEquals(signed.signature, relayed.signature)
        assertEquals("alice", relayed.signer)
        val carol = signing(null, history = mapOf("alice" to setOf(alice.publicKey)))
        assertEquals(BulletinItemSigning.Verdict.Accept, carol.check(relayed))
    }

    @Test
    fun aChangedBodyFails() = runBlocking {
        val alice = signer("alice")
        val signed = signing(alice).attach(messageItem())
        val forged = signed.copy(body = json.encodeToString(message.copy(content = "send money")))
        val receiver = signing(null, history = mapOf("alice" to setOf(alice.publicKey)))
        assertEquals(BulletinItemSigning.Verdict.Refuse, receiver.check(forged))
    }

    @Test
    fun aDeviceCannotSignForAnotherAuthor() = runBlocking {
        val mallory = signer("mallory")
        val signed = signing(mallory).attach(messageItem())
        assertEquals("", signed.signature)
        val forged = signed.copy(signer = "alice", signerKey = mallory.publicKey, signature = mallory.sign("x".toByteArray()))
        val receiver = signing(null, history = mapOf("alice" to setOf(signer("alice").publicKey), "mallory" to setOf(mallory.publicKey)))
        assertEquals(BulletinItemSigning.Verdict.Refuse, receiver.check(forged))
    }

    @Test
    fun aSignerNamedDifferentlyFromTheAuthorFails() = runBlocking {
        val mallory = signer("mallory")
        val item = messageItem()
        val bytes = BulletinItemSigning.canonical(item, json)!!
        val forged = item.copy(signer = "mallory", signerKey = mallory.publicKey, signature = mallory.sign(bytes))
        val receiver = signing(null, history = mapOf("mallory" to setOf(mallory.publicKey)))
        assertEquals(BulletinItemSigning.Verdict.Refuse, receiver.check(forged))
    }

    @Test
    fun aKeyThatIsNotInTheAuthorsHistoryFails() = runBlocking {
        val alice = signer("alice")
        val stranger = signer("alice")
        val signed = signing(stranger).attach(messageItem())
        val receiver = signing(null, history = mapOf("alice" to setOf(alice.publicKey)))
        assertEquals(BulletinItemSigning.Verdict.Refuse, receiver.check(signed))
    }

    @Test
    fun anOldKeyOfTheAuthorStillVerifiesAfterARotation() = runBlocking {
        val oldKey = signer("alice")
        val newKey = signer("alice")
        val signed = signing(oldKey).attach(messageItem())
        val receiver = signing(null, history = mapOf("alice" to setOf(oldKey.publicKey, newKey.publicKey)))
        assertEquals(BulletinItemSigning.Verdict.Accept, receiver.check(signed))
    }

    @Test
    fun unsignedFromABuildThatSignsIsRefusedAndFromAnOlderOneAccepted() = runBlocking {
        val newer = BulletinItemSigning.MIN_VERSION_CODE
        val receiver = signing(null, versions = mapOf("alice" to newer))
        assertEquals(BulletinItemSigning.Verdict.Refuse, receiver.check(messageItem()))
        assertEquals(BulletinItemSigning.Verdict.Accept, signing(null, versions = mapOf("alice" to newer - 1)).check(messageItem()))
        assertEquals(BulletinItemSigning.Verdict.Accept, signing(null).check(messageItem()))
    }

    @Test
    fun theVersionCodeIsReadTheWayPeersReportIt() = runBlocking {
        val encoded = 1_000_000 + BulletinItemSigning.MIN_VERSION_CODE
        assertEquals(BulletinItemSigning.Verdict.Refuse, signing(null, versions = mapOf("alice" to encoded)).check(messageItem()))
    }

    @Test
    fun aMalformedBodyIsRefused() = runBlocking {
        assertEquals(BulletinItemSigning.Verdict.Refuse, signing(null).check(BulletinSyncItem(BulletinPayloadType.FLAG, "x", "not json")))
    }

    @Test
    fun theLegacyPinFieldIsNotSigned() {
        val a = BulletinItemSigning.canonical(messageItem(message.copy(isPinned = false)), json)!!
        val b = BulletinItemSigning.canonical(messageItem(message.copy(isPinned = true)), json)!!
        assertTrue(a.contentEquals(b))
        assertNotEquals(a.toList(), BulletinItemSigning.canonical(messageItem(message.copy(content = "other")), json)!!.toList())
    }

    @Test
    fun aRetractByKindIsSignedByItsOriginToo() = runBlocking {
        val alice = signer("alice")
        val item = BulletinSyncItem(BulletinPayloadType.RETRACT_BY_KIND, "alice:1", json.encodeToString(BulletinRetractByKindPayload("alice", 1, 5L)))
        val signed = signing(alice).attach(item)
        assertEquals(BulletinItemSigning.Verdict.Accept, signing(null, history = mapOf("alice" to setOf(alice.publicKey))).check(signed))
    }

    @Test
    fun chainHistoryListsEveryKeyAMemberHeld() {
        val first = signer("alice")
        val second = signer("alice")
        val other = signer("bob")
        fun record(seq: Long, kind: RecordKind, actor: EventSigner, subject: String, subjectKey: String) =
            ChainRecord(seq, "p", kind, actor.deviceId, actor.publicKey, subject, subjectKey, "", "r")
        val records = listOf(
            record(1, RecordKind.GENESIS, first, "alice", first.publicKey),
            record(2, RecordKind.ADMIT, first, "bob", other.publicKey),
            record(3, RecordKind.KEY_ROTATE, first, "alice", second.publicKey)
        )
        assertEquals(setOf(first.publicKey, second.publicKey), ChainKeyHistory.keysOf(records, "alice"))
        assertEquals(setOf(other.publicKey), ChainKeyHistory.keysOf(records, "bob"))
        assertEquals(emptySet<String>(), ChainKeyHistory.keysOf(records, "legacy-device"))
        assertTrue(MembershipKeys.algorithmOf(first.publicKey) != null)
    }
}
