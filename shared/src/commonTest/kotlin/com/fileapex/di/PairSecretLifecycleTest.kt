package com.fileapex.di

import com.fileapex.data.db.PairSecretState
import com.fileapex.data.db.clearClusterData
import com.fileapex.domain.clipboard.ClipboardCrypto
import com.fileapex.membership.PairSecretBook
import com.fileapex.membership.PairSecretMessage
import com.fileapex.security.PairLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FA-116: two devices, each with its real roster database and chain, agree on a pair secret and let go of it. */
class PairSecretLifecycleTest : PlatformDatabaseTest() {
    private var clock = 1_800_000_000_000L

    /** "mac" sorts after "honor", so the phone makes the secrets. */
    private lateinit var honor: PairSide
    private lateinit var mac: PairSide

    @BeforeTest
    fun setUp() = runBlocking {
        honor = PairSide("honor", "mac") { clock }
        mac = PairSide("mac", "honor") { clock }
        honor.start(); mac.start()
        exchangePublicKeys()
    }

    @AfterTest
    fun tearDown() { honor.db.close(); mac.db.close() }

    private fun exchangePublicKeys() {
        honor.peerKey = mac.keys.publicKeyBase64()
        mac.peerKey = honor.keys.publicKeyBase64()
    }

    private suspend fun assertSettled() {
        assertTrue(honor.agreement.settled("mac"))
        assertTrue(mac.agreement.settled("honor"))
        assertEquals(honor.current().secretId, mac.current().secretId)
        assertEquals("up", mac.open(honor.seal("up")!!))
        assertEquals("down", honor.open(mac.seal("down")!!))
    }

    /** What the phone answers when the Mac shows it is ready: the message that carries a new secret. */
    private suspend fun offer(): PairSecretMessage = honor.agreement.handle("mac", mac.agreement.opening("honor")!!)!!

    @Test
    fun beforeAnAgreementNothingIsSealedWithV3AndClassicalMessagesAreTaken() = runBlocking {
        assertNull(mac.seal("x"))
        assertFalse(mac.agreement.settled("honor"))
        mac.book.requireClassicalAllowed("honor", waiting = false)
    }

    @Test
    fun theDeviceWithTheLowerIdStarts() = runBlocking { assertTrue(agree(honor, mac)); assertSettled() }

    @Test
    fun theOtherDeviceStarts() = runBlocking { assertTrue(agree(mac, honor)); assertSettled() }

    @Test
    fun bothStartAtTheSameTime() = runBlocking {
        listOf(async { agree(honor, mac) }, async { agree(mac, honor) }).awaitAll()
        if (!honor.agreement.settled("mac") || !mac.agreement.settled("honor")) agree(mac, honor)
        assertSettled()
    }

    @Test
    fun theSecretOnlyTravelsFromTheLowerIdAndIsForgottenOnceBothHoldIt() = runBlocking {
        val sent = mutableListOf<Pair<String, PairSecretMessage>>()
        mac.agreement.agree("honor") { out ->
            sent += "mac" to out
            honor.agreement.handle("mac", out).also { sent += "honor" to it!! }
        }
        assertTrue(sent.filter { it.first == "mac" }.all { it.second.secret.isEmpty() })
        assertEquals(1, sent.count { it.second.secret.isNotEmpty() })
        assertTrue(honor.rows().all { it.offer.isEmpty() })
        assertTrue(mac.rows().all { it.offer.isEmpty() })
    }

    @Test
    fun noSecretIsSentBeforeTheOtherDeviceShowedItCanTakeOne() = runBlocking {
        assertEquals("", honor.agreement.opening("mac")!!.secret)
        assertEquals(emptyList(), honor.rows())
    }

    @Test
    fun aLostReplyNeverLeavesOneSideUnableToRead() = runBlocking {
        for (lostAfter in 0..4) {
            var calls = 0
            suspend fun post(from: PairSide, to: PairSide, out: PairSecretMessage): PairSecretMessage? {
                val reply = to.agreement.handle(from.id, out)
                return if (calls++ == lostAfter) null else reply
            }
            honor.agreement.agree("mac") { post(honor, mac, it) }
            honor.seal("a")?.let { assertEquals("a", mac.open(it)) } ?: mac.book.requireClassicalAllowed("honor", waiting = false)
            mac.seal("b")?.let { assertEquals("b", honor.open(it)) } ?: honor.book.requireClassicalAllowed("mac", waiting = false)
            agree(mac, honor)
            assertSettled()
        }
    }

    @Test
    fun aRestartHalfwayGoesOnWithTheSameSecret() = runBlocking {
        honor.agreement.agree("mac") { out -> mac.agreement.handle("honor", out).takeIf { out.secret.isEmpty() } }
        val offered = honor.current().secretId
        honor.agreement = honor.newAgreement()
        mac.agreement = mac.newAgreement()
        agree(honor, mac)
        assertSettled()
        assertEquals(offered, honor.current().secretId)
    }

    @Test
    fun anAttackerWithoutThePairKeyCannotPlaceASecret() = runBlocking {
        val offer = offer()
        assertNull(mac.agreement.handle("honor", offer.copy(proof = "AAAA")))
        assertNull(mac.agreement.handle("honor", offer.copy(secret = "AAAA")))
        assertNull(mac.agreement.handle("honor", offer.copy(id = "x")))
        assertEquals(emptyList(), mac.rows())
    }

    @Test
    fun theDeviceWithTheHigherIdCannotHandOutASecret() = runBlocking {
        val offer = offer()
        assertNull(honor.agreement.handle("mac", offer))
        assertEquals(1, honor.rows().size)
    }

    @Test
    fun aDifferentViewOfThePublicKeysNeverBecomesActive() = runBlocking {
        mac.peerKey = ClipboardCrypto.generateKeyPair().publicKeyBase64()
        assertFalse(agree(honor, mac))
        assertNull(honor.seal("x"))
        assertNull(mac.seal("x"))
        exchangePublicKeys()
        assertTrue(agree(honor, mac))
        assertSettled()
    }

    @Test
    fun onceAgreedAClassicalMessageIsRefusedExceptAFileThatWasAlreadyWaiting() = runBlocking<Unit> {
        agree(honor, mac)
        assertFails { mac.book.requireClassicalAllowed("honor", waiting = false) }
        mac.book.requireClassicalAllowed("honor", waiting = true)
        clock += PairSecretBook.READ_AFTER_MS + 1
        assertFails { mac.book.requireClassicalAllowed("honor", waiting = true) }
    }

    @Test
    fun aKeyRotationKeepsTheOldLockForReadingForThreeDays() = runBlocking {
        agree(honor, mac)
        val waitingUp = honor.seal("up")!!
        val waitingDown = mac.seal("down")!!
        val first = honor.current().secretId
        honor.keys = ClipboardCrypto.generateKeyPair()
        exchangePublicKeys()
        assertFalse(honor.agreement.settled("mac"))
        assertFalse(mac.agreement.settled("honor"))
        assertEquals("between", mac.open(honor.seal("between")!!))
        agree(mac, honor)
        assertSettled()
        assertNotEquals(first, honor.current().secretId)
        assertEquals("up", mac.open(waitingUp))
        assertEquals("down", honor.open(waitingDown))
        assertFails { mac.book.requireClassicalAllowed("honor", waiting = false) }
        clock += PairSecretBook.READ_AFTER_MS + 1
        assertFails { mac.open(waitingUp) }
        mac.agreement.purgeExpired()
        assertEquals(1, mac.rows().size)
        assertFails { mac.book.requireClassicalAllowed("honor", waiting = true) }
        assertSettled()
    }

    @Test
    fun aRotationDoesNotReopenTheDoorForWaitingClassicalFiles() = runBlocking<Unit> {
        agree(honor, mac)
        clock += PairSecretBook.READ_AFTER_MS + 1
        honor.keys = ClipboardCrypto.generateKeyPair()
        exchangePublicKeys()
        agree(honor, mac)
        assertFails { mac.book.requireClassicalAllowed("honor", waiting = true) }
    }

    @Test
    fun anUnknownSecretIsRefusedAndAsksForANewAgreement() = runBlocking {
        agree(honor, mac)
        mac.db.pairSecretDao().deleteAll()
        val sealed = honor.seal("lost")!!
        assertFails { mac.open(sealed) }
        assertFalse(mac.agreement.settled("honor"))
        agree(mac, honor)
        assertSettled()
    }

    @Test
    fun aDeviceThatSeesAnUnknownSecretAsksAgainEvenWhenItHoldsOne() = runBlocking {
        agree(honor, mac)
        val foreign = PairLock.seal(ByteArray(32) { 5 }, PairLock.newId(), byteArrayOf(1), "honor", "mac", "c")
        assertFails { mac.open(foreign) }
        assertFalse(mac.agreement.settled("honor"))
        agree(mac, honor)
        assertSettled()
    }

    @Test
    fun aRemovalDeletesTheSecretOnBothSides() = runBlocking {
        agree(honor, mac)
        mac.remove()
        assertEquals(emptyList(), mac.rows())
        honor.seed.remove("mac")
        assertEquals(emptyList(), honor.rows())
    }

    @Test
    fun aRemovedDeviceCannotGetASecretBack() = runBlocking {
        val offer = offer()
        mac.remove()
        assertNull(mac.agreement.handle("honor", offer))
        honor.remove()
        assertNull(honor.agreement.opening("mac"))
        assertEquals(emptyList(), mac.rows() + honor.rows())
    }

    @Test
    fun pairingAgainInPersonStartsWithANewSecret() = runBlocking {
        agree(honor, mac)
        val old = honor.current().secretId
        honor.applier.pairedInPerson("mac", honor.seed.log.view().state.seq)
        mac.applier.pairedInPerson("honor", mac.seed.log.view().state.seq)
        assertEquals(emptyList(), honor.rows() + mac.rows())
        agree(mac, honor)
        assertSettled()
        assertNotEquals(old, honor.current().secretId)
    }

    @Test
    fun aRemovedDeviceThatIsPairedAgainAgreesAnew() = runBlocking {
        agree(honor, mac)
        mac.remove(); honor.remove()
        mac.seed.admit("honor", key = ChainSeed.Dev("honor").key)
        honor.seed.admit("mac", key = ChainSeed.Dev("mac").key)
        assertTrue(agree(honor, mac))
        assertSettled()
    }

    @Test
    fun aWipeAndALeaveDeleteEverySecret() = runBlocking {
        agree(honor, mac)
        clearClusterData(mac.db)
        assertEquals(emptyList(), mac.rows())
        honor.repo.forgetCluster()
        assertEquals(emptyList(), honor.rows())
    }

    @Test
    fun joiningAnotherClusterDropsTheSecretsOfTheOldOne() = runBlocking {
        agree(honor, mac)
        mac.repo.forgetClusterExcept("host")
        assertEquals(emptyList(), mac.rows())
    }

    @Test
    fun aRosterRefreshKeepsTheSecretOfAnActiveMember() = runBlocking {
        agree(honor, mac)
        mac.applier.apply(mac.seed.log.view())
        assertEquals(PairSecretState.CONFIRMED.name, mac.current().state)
        assertNotNull(mac.seal("x"))
        assertSettled()
    }
}
