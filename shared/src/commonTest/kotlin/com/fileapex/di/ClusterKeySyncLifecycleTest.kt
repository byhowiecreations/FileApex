package com.fileapex.di

import com.fileapex.cloud.seal.ClusterKeyHandover
import com.fileapex.cloud.seal.ClusterKeySync
import com.fileapex.cloud.seal.ClusterRecordKey
import com.fileapex.cloud.seal.ClusterRecordKeys
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.membership.ChainApplier
import com.fileapex.membership.ChainState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** FA-117: paired members end up with one cloud record key, on a real chain, applier and roster database. */
class ClusterKeySyncLifecycleTest : PlatformDatabaseTest() {
    /** Another device: it takes a better key and answers with its own under the same handover rule as the app. */
    private class Peer(var key: ClusterRecordKey?) {
        var reachable = true
        var asked = 0
        var whileAnswering: () -> Unit = {}
    }

    private val savedRead = ClusterRecordKeys.read
    private val savedWrite = ClusterRecordKeys.write
    private val savedChanged = ClusterRecordKeys.onChanged
    private var stored = ""
    private var clock = 1_800_000_000_000L
    private var online = emptySet<String>()
    private val peers = LinkedHashMap<String, Peer>()

    private lateinit var db: FileApexDatabase
    private lateinit var seed: ChainSeed
    private lateinit var applier: ChainApplier
    private lateinit var sync: ClusterKeySync

    @BeforeTest
    fun setUp() = runBlocking {
        db = newTestDatabase()
        seed = ChainSeed(db, selfId = "mac").start()
        applier = ChainApplier("mac", RoomChainEffects(RoomTlsPinStore(db.tlsPinDao()), db.membershipDao()), { clock })
        ClusterRecordKeys.read = { stored }
        ClusterRecordKeys.write = { stored = it }
        ClusterRecordKeys.onChanged = {}
        ClusterRecordKeys.forgetForTests()
        sync = newSync()
    }

    @AfterTest
    fun tearDown() {
        ClusterRecordKeys.read = savedRead
        ClusterRecordKeys.write = savedWrite
        ClusterRecordKeys.onChanged = savedChanged
        ClusterRecordKeys.forgetForTests()
        db.close()
    }

    private fun newSync() = ClusterKeySync(
        online = { online },
        devices = { peers.keys.map(::entity) },
        chain = { seed.log.view().state },
        exchange = { device -> exchange(device.deviceId) },
        now = { clock }
    )

    private fun entity(id: String) = PairedDeviceEntity(
        deviceId = id, deviceName = id, lastKnownIp = "192.168.1.20", port = 8080,
        publicKeyHash = "h", publicKey = "key-$id", rootPath = "/", clusterVersion = 10L
    )

    private suspend fun exchange(id: String): String? {
        val peer = peers.getValue(id)
        peer.asked++
        if (!peer.reachable) return null
        val state: ChainState = seed.log.view().state
        val mine = ClusterRecordKeys.current()
        if (mine != null && ClusterKeyHandover.mayHand(state, id, mine) && mine.beats(peer.key)) peer.key = mine
        val theirs = peer.key?.takeIf { state.member(id)?.active == true } ?: return ""
        peer.whileAnswering()
        ClusterRecordKeys.adopt(theirs)
        return theirs.id
    }

    private suspend fun join(id: String, key: ClusterRecordKey? = ClusterRecordKey.generate()): Peer {
        val peer = Peer(key)
        peers[id] = peer
        online = online + id
        seed.admit(id)
        return peer
    }

    /** A removed device comes back only with a new signing key. */
    private suspend fun pairAgain(id: String) = seed.admit(id, key = ChainSeed.Dev(id).key)

    /** A better key found in one round goes to the others in the next, which the app starts itself when the key changes. */
    private suspend fun settle() = repeat(2) { sync.syncOnce() }

    private fun mine() = ClusterRecordKeys.current()!!.id

    @Test
    fun twoPairedDevicesThatEachMadeAKeyEndUpWithTheSameOne() = runBlocking {
        val own = ClusterRecordKeys.ensure()!!
        val phone = join("phone")
        val theirs = phone.key!!.id
        assertNotEquals(own.id, theirs)
        sync.syncOnce()
        assertEquals(minOf(own.id, theirs), mine())
        assertEquals(mine(), phone.key!!.id)
    }

    @Test
    fun aDeviceOnlineBeforeItsAdmissionGetsTheKeyOnceItIsAdmitted() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = Peer(null)
        peers["phone"] = phone
        online = setOf("phone")
        sync.syncOnce()
        assertEquals(0, phone.asked)
        seed.admit("phone")
        sync.syncOnce()
        assertEquals(mine(), phone.key!!.id)
    }

    @Test
    fun membersThatAgreeAreNotAskedAgain() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        repeat(5) { sync.syncOnce(); clock += 60_000L }
        assertEquals(1, phone.asked)
    }

    @Test
    fun theKeyOfARemovalReachesTheOthersAndNeverTheRemovedDevice() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        val tablet = join("tablet")
        settle()
        val before = mine()
        val askedBefore = phone.asked
        seed.remove("phone", project = false)
        applier.apply(seed.log.view())
        assertNotEquals(before, mine())
        sync.syncOnce()
        assertEquals(mine(), tablet.key!!.id)
        assertEquals(before, phone.key!!.id)
        assertEquals(askedBefore, phone.asked)
    }

    @Test
    fun aMemberThatWasOfflineDuringTheRemovalCatchesUpWhenItReturns() = runBlocking {
        ClusterRecordKeys.ensure()
        join("phone")
        val tablet = join("tablet")
        settle()
        online = online - "tablet"
        seed.remove("phone", project = false)
        applier.apply(seed.log.view())
        sync.syncOnce()
        assertNotEquals(mine(), tablet.key!!.id)
        online = online + "tablet"
        sync.cameOnline("tablet")
        sync.syncOnce()
        assertEquals(mine(), tablet.key!!.id)
    }

    @Test
    fun aRemovedDevicePairedAgainGetsTheCurrentKey() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        sync.syncOnce()
        seed.remove("phone", project = false)
        applier.apply(seed.log.view())
        sync.syncOnce()
        assertNotEquals(mine(), phone.key!!.id)
        pairAgain("phone")
        sync.syncOnce()
        assertEquals(mine(), phone.key!!.id)
    }

    @Test
    fun aDeviceThatLeftAndJoinsWithoutAKeyGetsTheRenewedOne() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        sync.syncOnce()
        val before = mine()
        seed.leave("phone", project = false)
        applier.apply(seed.log.view())
        phone.key = null
        assertNotEquals(before, mine())
        sync.syncOnce()
        assertNull(phone.key)
        pairAgain("phone")
        sync.syncOnce()
        assertEquals(mine(), phone.key!!.id)
    }

    @Test
    fun aDeviceWithoutAKeyTakesTheOneOfTheClusterBeforeItMakesItsOwn() = runBlocking {
        val phone = join("phone")
        sync.syncOnce()
        assertEquals(phone.key!!.id, mine())
    }

    @Test
    fun aRestartStillFindsAMemberThatHoldsAnotherKey() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        sync.syncOnce()
        phone.key = ClusterRecordKey.generate(5)
        sync = newSync()
        sync.syncOnce()
        assertEquals(phone.key!!.id, mine())
    }

    @Test
    fun aMemberThatDoesNotAnswerIsRetriedLessAndLessButAtOnceWhenItComesBack() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        phone.reachable = false
        repeat(30) { sync.syncOnce(); clock += 60_000L }
        assertEquals(5, phone.asked)
        phone.reachable = true
        sync.cameOnline("phone")
        sync.syncOnce()
        assertEquals(mine(), phone.key!!.id)
    }

    @Test
    fun aKeyThatChangesWhileAMemberAnswersIsNotCountedAsAFailedAttempt() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone")
        val better = ClusterRecordKey.generate(9)
        phone.whileAnswering = { ClusterRecordKeys.adopt(better) }
        sync.syncOnce()
        assertNotEquals(better.id, phone.key!!.id)
        sync.syncOnce()
        assertEquals(better.id, phone.key!!.id)
    }

    @Test
    fun aBetterKeyFromOneMemberIsPassedOnToTheOthersWithoutAnotherTrigger() = runBlocking {
        ClusterRecordKeys.ensure()
        val phone = join("phone", ClusterRecordKey.generate(1))
        val tablet = join("tablet", ClusterRecordKey.generate(9))
        val best = tablet.key!!.id
        ClusterRecordKeys.onChanged = { sync.poke() }
        val running = launch { sync.run() }
        sync.poke()
        withTimeout(10_000L) { while (phone.key!!.id != best) delay(5) }
        running.cancel()
        assertEquals(best, mine())
    }
}
