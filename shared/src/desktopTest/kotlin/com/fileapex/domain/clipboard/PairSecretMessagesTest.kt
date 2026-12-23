package com.fileapex.domain.clipboard

import com.fileapex.cloud.FcmWakeProtocol
import com.fileapex.cloud.NotePushCrypto
import com.fileapex.cloud.SealedNoteFields
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.di.PairSide
import com.fileapex.di.agree
import com.fileapex.membership.PairSecretBook
import com.fileapex.security.PairLock
import com.fileapex.security.tls.ClipboardPairCrypto
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FA-116: what this app seals for a member and accepts from it, before and after the pair agreed on a secret. "zz-honor" is the other device. */
class PairSecretMessagesTest {
    private val selfId = loadLocalIdentity().deviceId
    private val peerId = "zz-honor"
    private val self = PairSide(selfId, peerId) { System.currentTimeMillis() }
    private val peer = PairSide(peerId, selfId) { System.currentTimeMillis() }
    private val peerKey get() = peer.keys.publicKeyBase64()

    @Before
    fun setUp() = runBlocking {
        self.start(); peer.start()
        self.applier.apply(self.seed.log.view())
        self.keys = ClipboardE2ee.keyPair()
        self.peerKey = peerKey
        peer.peerKey = ClipboardE2ee.publicKeyBase64()
        self.db.membershipDao().adoptE2eeKey(peerId, peerKey)
        FileApexServices.installMembershipForTest(self.repo, null, self.db)
        PeerE2eeVersions.update(listOf(self.repo.getDevice(peerId)!!.copy(clientVersionCode = 9_999)))
    }

    @After
    fun tearDown() {
        PeerE2eeVersions.update(emptyList())
        FileApexServices.installMembershipForTest(null, null, null)
        self.db.close(); peer.db.close()
    }

    private suspend fun seal(text: String, context: String = "") = ClipboardE2ee.encrypt(text.encodeToByteArray(), selfId, peerId, peerKey, context)
    private suspend fun open(sealed: String, context: String = "", waiting: Boolean = false) =
        ClipboardE2ee.decrypt(sealed, selfId, peerId, peerKey, context, waiting).decodeToString()

    /** A message of the peer in the older format. */
    private fun classicalFromPeer(text: String): String = ClipboardCrypto.encrypt(
        text.encodeToByteArray(), peer.keys.privateKey, ClipboardE2ee.keyPair().publicKey, ClipboardCrypto.pairSalt(selfId, peerId)
    )

    private suspend fun fails(block: suspend () -> Unit): Boolean = try {
        block(); false
    } catch (_: Exception) {
        true
    }

    @Test
    fun beforeAnAgreementTheOlderFormatIsWrittenAndRead() = runBlocking {
        assertNull(PairLock.secretIdOf(seal("hi")))
        assertEquals("hi", open(classicalFromPeer("hi")))
    }

    @Test
    fun afterAnAgreementEveryMessageUsesThePairSecret() = runBlocking {
        assertTrue(agree(self, peer))
        val sealed = seal("hi", "note:1")
        assertEquals(self.current().secretId, PairLock.secretIdOf(sealed))
        assertEquals("hi", peer.book.open(sealed, selfId, peerId, "note:1").decodeToString())
        assertEquals("back", open(peer.seal("back", "note:2")!!, "note:2"))
        assertTrue(fails { open(peer.seal("back", "note:2")!!, "note:3") })
    }

    @Test
    fun afterAnAgreementAnOlderMessageIsRefusedExceptAWaitingFileKey() = runBlocking {
        agree(self, peer)
        assertTrue(fails { open(classicalFromPeer("hi")) })
        assertEquals("hi", open(classicalFromPeer("hi"), waiting = true))
    }

    @Test
    fun aDamagedNewMessageIsNeverTakenForAnOlderOne() = runBlocking {
        listOf("v3.", "v3.zz", "v3.00112233aabbccdd.", "v3." + classicalFromPeer("hi")).forEach { assertTrue(it, fails { open(it) }) }
    }

    @Test
    fun pinAnnouncementsStayOnTheOlderLock() = runBlocking {
        agree(self, peer)
        val sealed = ClipboardPairCrypto.encrypt("pin".encodeToByteArray(), selfId, peerId, peerKey)
        assertNull(PairLock.secretIdOf(sealed))
        assertEquals("pin", ClipboardPairCrypto.decrypt(classicalFromPeer("pin"), selfId, peerId, peerKey).decodeToString())
    }

    @Test
    fun aNotePushUsesThePairSecretAndAnOlderOneIsDropped() = runBlocking {
        agree(self, peer)
        val sealed = NotePushCrypto.sealFor(peerId, "n1", SealedNoteFields(content = "lake house"))!!
        assertNotNull(PairLock.secretIdOf(sealed))
        assertTrue(peer.book.open(sealed, selfId, peerId, "note:n1").decodeToString().contains("lake house"))
        fun push(value: String) = mapOf(
            FcmWakeProtocol.KEY_TYPE to FcmWakeProtocol.TYPE_NOTE_INLINE, FcmWakeProtocol.KEY_SOURCE_DEVICE_ID to peerId,
            FcmWakeProtocol.KEY_NOTE_ID to "n1", FcmWakeProtocol.KEY_SENDER_PUBLIC_KEY to peerKey, FcmWakeProtocol.KEY_SEALED to value
        )
        val body = """{"content":"from the phone"}"""
        assertEquals("from the phone", NotePushCrypto.unseal(push(peer.seal(body, "note:n1")!!))?.get(FcmWakeProtocol.Keys.CONTENT))
        assertNull(NotePushCrypto.unseal(push(classicalFromPeer(body))))
    }

    @Test
    fun theLongestInlineNoteStillFitsAPush() = runBlocking {
        agree(self, peer)
        val fields = SealedNoteFields(content = "x".repeat(NotePushCrypto.MAX_SEALED_INLINE_BYTES), driveFileId = "d".repeat(44), checksum = "c".repeat(64), attachmentName = "a".repeat(120), attachmentSize = Long.MAX_VALUE)
        val (sealed, hasContent) = NotePushCrypto.sealForWithinLimit(peerId, "n1", fields)!!
        assertTrue(hasContent)
        assertTrue("got ${sealed.length}", sealed.length <= NotePushCrypto.MAX_SEALED_CHARS)
    }

    @Test
    fun aFileKeyWaitingToBeSentIsSealedAgainOnceThePairAgreed() = runBlocking {
        val before = mapOf(peerId to seal("key"))
        assertFalse(self.book.hasOlderLock(before))
        agree(self, peer)
        assertTrue(self.book.hasOlderLock(before))
        assertFalse(self.book.hasOlderLock(mapOf(peerId to seal("key"))))
        assertFalse("a device without a secret keeps the older lock", self.book.hasOlderLock(mapOf("someone" to before.getValue(peerId))))
    }

    @Test
    fun theDriveRelayUsesBothRules() {
        val drive = File("src/commonMain/kotlin/com/fileapex/cloud/drive")
        assertTrue(File(drive, "DriveRelaySender.kt").readText().contains("hasOlderLock("))
        assertTrue(File(drive, "DriveRelayCoordinator.kt").readText().contains("waiting = true"))
        assertEquals("a file waits in Drive as long as an old secret can be read", 72L * 3_600_000L, PairSecretBook.READ_AFTER_MS)
    }

    @Test
    fun onlyTheDriveRelayMayTakeAWaitingMessage() {
        val users = File("src/commonMain/kotlin").walkTopDown().filter { it.extension == "kt" && it.readText().contains("waiting = true") }.map { it.name }.toList()
        assertEquals(listOf("DriveRelayCoordinator.kt"), users)
    }
}
