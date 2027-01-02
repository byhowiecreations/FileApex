package com.fileapex.data.bulletin

import com.fileapex.cloud.FcmWakeProtocol
import com.fileapex.cloud.NotePushCrypto
import com.fileapex.cloud.SealedNoteFields
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.di.PairSide
import com.fileapex.di.agree
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.domain.clipboard.PeerE2eeVersions
import com.fileapex.membership.ChainBootstrap
import com.fileapex.membership.ChainRecord
import com.fileapex.membership.ChainReplicator
import com.fileapex.membership.ChainSigning
import com.fileapex.membership.ChainTick
import com.fileapex.membership.ChainTransport
import com.fileapex.membership.MembershipHub
import com.fileapex.domain.peer.PeerNodeState
import com.fileapex.security.PairLock
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A post for a linked phone without a direct route goes through Google, sealed and signed, and is taken in like a direct copy. "zz-phone" is the other device. */
class BulletinCloudPushTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val selfId = loadLocalIdentity().deviceId
    private val peerId = "zz-phone"
    private val self = PairSide(selfId, peerId) { System.currentTimeMillis() }
    private val peer = PairSide(peerId, selfId) { System.currentTimeMillis() }
    private val peerKey get() = peer.keys.publicKeyBase64()
    private val repository = BulletinBoardRepository(self.db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sent = CopyOnWriteArrayList<Pair<String, BulletinSyncItem>>()
    private val woken = CopyOnWriteArrayList<String>()
    private var online = false
    private var fits = true
    private var sealedBeforeAgreement: String? = null
    private val push = BulletinCloudPush({ id, item -> if (fits) sent += id to item; fits }, { woken += it })
    private val engine by lazy { BulletinBoardSyncEngine(self.db, repository, scope, push) { online } }
    private val oldProvider = ChainSigning.provider
    private val now get() = System.currentTimeMillis()

    @Before
    fun setUp() = runBlocking {
        self.start(); peer.start()
        self.applier.apply(self.seed.log.view())
        self.keys = ClipboardE2ee.keyPair()
        self.peerKey = peerKey
        peer.peerKey = ClipboardE2ee.publicKeyBase64()
        self.db.membershipDao().adoptE2eeKey(peerId, peerKey)
        self.repo.recordPeerVersion(peerId, "v0.24.3", BulletinCloudPush.MIN_VERSION_CODE)
        val none = object : ChainTransport {
            override suspend fun push(peerId: String, records: List<ChainRecord>, profiles: List<PeerNodeState>) = null
            override suspend fun pull(peerId: String) = null
            override suspend fun join(peerId: String, key: String, tlsPin: String, profile: PeerNodeState?) = null
        }
        val signer = self.seed.dev(selfId).signer
        ChainSigning.provider = { signer }
        val log = self.seed.log
        val replicator = ChainReplicator(log, none)
        val tick = ChainTick(selfId, log, replicator, none, ChainBootstrap(log) { signer }, { signer })
        FileApexServices.installMembershipForTest(self.repo, MembershipHub(log, replicator, tick, { setOf(selfId, peerId) }) {}, self.db)
        PeerE2eeVersions.update(self.repo.listDevices())
        sealedBeforeAgreement = NotePushCrypto.sealItem(peerId, peerItem())
        assertTrue(agree(self, peer))
    }

    @After
    fun tearDown() {
        scope.cancel()
        ChainSigning.provider = oldProvider
        PeerE2eeVersions.update(emptyList())
        FileApexServices.installMembershipForTest(null, null, null)
        self.db.close(); peer.db.close()
    }

    private suspend fun ownPost(id: String = "note-1", text: String = "lake house", at: Long = now) =
        MessageEntity(id, selfId, "Desk", text, BulletinContentType.TEXT, at).also { self.db.messageDao().upsert(it) }

    private suspend fun waitFor(what: String, done: suspend () -> Boolean) {
        try {
            withTimeout(5_000) { while (!done()) delay(10) }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("never happened: $what")
        }
    }

    private suspend fun peerItem(id: String = "note-9", text: String = "from the phone", at: Long = now): BulletinSyncItem {
        val item = BulletinSyncItem(BulletinPayloadType.MESSAGE, id, json.encodeToString(BulletinMessagePayload.serializer(), BulletinMessagePayload(id, peerId, "Phone", text, 0, at)))
        val key = self.seed.dev(peerId).signer
        return item.copy(signer = peerId, signerKey = key.publicKey, signature = key.sign(BulletinItemSigning.canonical(item, json)!!))
    }

    private suspend fun pushFromPeer(item: BulletinSyncItem): Map<String, String> {
        val fields = Json.encodeToString(SealedNoteFields.serializer(), SealedNoteFields(item = item))
        return mapOf(
            FcmWakeProtocol.KEY_TYPE to FcmWakeProtocol.TYPE_NOTE_INLINE, FcmWakeProtocol.KEY_SOURCE_DEVICE_ID to peerId,
            FcmWakeProtocol.KEY_NOTE_ID to item.payloadId, FcmWakeProtocol.KEY_SENDER_PUBLIC_KEY to peerKey,
            FcmWakeProtocol.KEY_SEALED to peer.seal(fields, NotePushCrypto.context(item.payloadId))!!
        )
    }

    private suspend fun receive(data: Map<String, String>) = BulletinCloudPush.receive(NotePushCrypto.unseal(data)!!, engine)

    @Test
    fun aPostForAPhoneThatIsAwayGoesThroughGoogleSignedByItsAuthor() = runBlocking {
        engine.publishMessage(ownPost())
        waitFor("the push") { sent.isNotEmpty() }
        val (target, item) = sent.single()
        assertEquals(peerId, target)
        assertEquals("note-1", item.payloadId)
        assertEquals(selfId, item.signer)
        assertTrue(item.signature.isNotEmpty())
        assertEquals("the phone pulls the board itself when it is back", 0, self.db.outboxDao().count())
    }

    @Test
    fun aDeleteAndALockFollowTheSameWay() = runBlocking {
        ownPost()
        engine.publishFlag(repository.setPinned("note-1", true))
        waitFor("the lock") { sent.any { it.second.payloadType == BulletinPayloadType.FLAG } }
        repository.setPinned("note-1", false)
        repository.deleteMessage("note-1")
        engine.publishTombstone("note-1")
        waitFor("the delete") { sent.any { it.second.payloadType == BulletinPayloadType.TOMBSTONE } }
    }

    @Test
    fun aPhoneThatIsReachableGetsItDirectlyAndGoogleOnlyOnceThatFailed() = runBlocking {
        online = true
        engine.publishMessage(ownPost())
        assertEquals(1, self.db.outboxDao().count())
        assertTrue("nothing goes to Google before the direct attempt", sent.isEmpty())
        waitFor("the fallback") { sent.isNotEmpty() }
        assertEquals("the direct copy stays queued", 1, self.db.outboxDao().count())
        waitFor("the attempt is counted") { self.db.outboxDao().getForDevice(peerId, 5).single().retryCount == 1 }
        engine.drainOutbox()
        engine.publishMessage(ownPost("note-2"))
        waitFor("the second post") { sent.size > 1 }
        assertEquals(listOf("note-1", "note-2"), sent.map { it.second.payloadId })
    }

    @Test
    fun onlyThisDevicesOwnRecentPostsGoThroughGoogle() = runBlocking {
        val others = MessageEntity("other", peerId, "Phone", "hi", BulletinContentType.TEXT, now).also { self.db.messageDao().upsert(it) }
        engine.publishMessage(others)
        engine.publishMessage(ownPost("old", at = now - 2 * BulletinCloudPush.NEWS_MS))
        engine.publishMessage(ownPost("new"))
        waitFor("the new post") { sent.any { it.second.payloadId == "new" } }
        assertEquals(listOf("new"), sent.map { it.second.payloadId })
    }

    @Test
    fun aPostThatDoesNotFitWakesThePhoneInstead() = runBlocking {
        fits = false
        engine.publishMessage(ownPost())
        waitFor("the wake") { woken.isNotEmpty() }
        assertEquals(listOf(peerId), woken.toList())
    }

    @Test
    fun aSetThatDoesNotFitWakesThePhoneOnce() = runBlocking {
        fits = false
        engine.publishMessages(listOf(ownPost("a"), ownPost("b"), ownPost("c")))
        waitFor("the wake") { woken.isNotEmpty() }
        delay(300)
        assertEquals(listOf(peerId), woken.toList())
    }

    @Test
    fun aSetIsQueuedAndDeletedAsOne() = runBlocking {
        online = true
        engine.publishMessages(listOf(ownPost("a"), ownPost("b")))
        assertEquals(listOf("a", "b"), self.db.outboxDao().getForDevice(peerId, 5).map { it.payloadId })
        listOf("a", "b").forEach { repository.deleteMessage(it) }
        engine.publishTombstones(listOf("a", "b"))
        assertEquals(2, self.db.outboxDao().getForDevice(peerId, 9).count { it.payloadType == BulletinPayloadType.TOMBSTONE })
    }

    @Test
    fun onlyAPhoneOnABuildThatReadsItIsSentOne() = runBlocking {
        val phone = self.repo.getDevice(peerId)!!
        assertTrue(BulletinCloudPush.reads(phone))
        assertFalse(BulletinCloudPush.reads(phone.copy(clientVersionCode = BulletinCloudPush.MIN_VERSION_CODE - 1)))
        assertTrue(BulletinCloudPush.reads(phone.copy(clientVersionCode = 2_026_000 + BulletinCloudPush.MIN_VERSION_CODE)))
        assertFalse("a GitHub build carries the year in front of its code", BulletinCloudPush.reads(phone.copy(clientVersionCode = 2_026_000 + BulletinCloudPush.MIN_VERSION_CODE - 1)))
        assertFalse(BulletinCloudPush.reads(phone.copy(os = "macOS")))
        assertFalse(BulletinCloudPush.reads(phone.copy(os = "iOS")))
    }

    @Test
    fun thePushIsLockedWithThePairSecretAndALongPostIsNotSealed() = runBlocking {
        val item = peerItem(text = "x".repeat(1_500))
        val sealed = NotePushCrypto.sealItem(peerId, item)!!
        assertNotNull(PairLock.secretIdOf(sealed))
        assertTrue("got ${sealed.length}", sealed.length <= NotePushCrypto.MAX_SEALED_CHARS)
        assertNull(NotePushCrypto.sealItem(peerId, peerItem(text = "x".repeat(3_000))))
    }

    @Test
    fun nothingIsSealedForAPairWithoutASecret() = runBlocking {
        assertNull(sealedBeforeAgreement)
        assertNotNull(NotePushCrypto.sealItem(peerId, peerItem()))
    }

    @Test
    fun aPushedPostIsStoredAsWrittenAndTheDirectCopyChangesNothing() = runBlocking {
        val at = now - 60_000
        ownPost("newer", at = now)
        val item = peerItem(at = at)
        receive(pushFromPeer(item))
        val stored = self.db.messageDao().getById("note-9")!!
        assertEquals(listOf("from the phone", "Phone", peerId, at), listOf(stored.content, stored.senderName, stored.originDeviceId, stored.timestamp))
        engine.processIncomingBatch(BulletinSyncBatch("later", peerId, listOf(item)))
        assertEquals(stored, self.db.messageDao().getById("note-9"))
    }

    @Test
    fun aPushedPostThatIsUnsignedChangedOrDeletedIsNotStored() = runBlocking {
        ownPost("newer", at = now)
        val item = peerItem(at = now - 60_000)
        receive(pushFromPeer(item.copy(signer = "", signerKey = "", signature = "")))
        receive(pushFromPeer(item.copy(body = item.body.replace("from the phone", "send money"))))
        assertNull(self.db.messageDao().getById("note-9"))
        repository.deleteMessage("note-9")
        receive(pushFromPeer(item))
        assertNull(self.db.messageDao().getById("note-9"))
    }

    @Test
    fun aPushWithADamagedItemIsDroppedWithoutStoppingTheApp() = runBlocking {
        receive(pushFromPeer(BulletinSyncItem(BulletinPayloadType.TOMBSTONE, "note-9", "{")))
        BulletinCloudPush.receive(mapOf(FcmWakeProtocol.KEY_SOURCE_DEVICE_ID to peerId, FcmWakeProtocol.KEY_BULLETIN_ITEM to "{"), engine)
        assertEquals(0, self.db.tombstoneDao().countById("note-9"))
    }

    @Test
    fun aPushThatIsNotSealedIsRefused() = runBlocking {
        val item = json.encodeToString(BulletinSyncItem.serializer(), peerItem())
        val plain = mapOf(
            FcmWakeProtocol.KEY_TYPE to FcmWakeProtocol.TYPE_NOTE_INLINE, FcmWakeProtocol.KEY_SOURCE_DEVICE_ID to peerId,
            FcmWakeProtocol.KEY_NOTE_ID to "note-9", FcmWakeProtocol.KEY_BULLETIN_ITEM to item
        )
        assertNull(NotePushCrypto.unseal(plain))
    }

    @Test
    fun theReceiverTakesPostsOnlyThroughTheCheckedPath() {
        val service = java.io.File("src/androidGoogle/kotlin/com/fileapex/cloud/FileApexFcmMessagingService.kt").readText()
        assertTrue(service.contains("BulletinCloudPush.receive("))
        listOf("addNote(", "applyRemoteRetract(").forEach { assertFalse(it, service.contains(it)) }
    }
}
