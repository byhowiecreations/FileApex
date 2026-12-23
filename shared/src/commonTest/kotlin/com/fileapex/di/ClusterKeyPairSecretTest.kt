package com.fileapex.di

import com.fileapex.cloud.seal.ClusterKeyHandover
import com.fileapex.cloud.seal.ClusterKeyRenewal
import com.fileapex.cloud.seal.ClusterKeySync
import com.fileapex.cloud.seal.ClusterRecordKey
import com.fileapex.cloud.seal.ClusterRecordKeys
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.security.PairLock
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FA-116: the cloud record key goes to a member that has a pair secret only under it, and is replaced once every member has one. */
class ClusterKeyPairSecretTest : PlatformDatabaseTest() {
    private val clock = 1_800_000_000_000L
    private lateinit var honor: PairSide
    private lateinit var mac: PairSide
    private val savedRead = ClusterRecordKeys.read
    private val savedWrite = ClusterRecordKeys.write
    private val savedChanged = ClusterRecordKeys.onChanged
    private var stored = ""
    private var changes = 0

    @BeforeTest
    fun setUp() = runBlocking<Unit> {
        honor = PairSide("honor", "mac") { clock }
        mac = PairSide("mac", "honor") { clock }
        honor.start(); mac.start()
        honor.peerKey = mac.keys.publicKeyBase64()
        mac.peerKey = honor.keys.publicKeyBase64()
        ClusterRecordKeys.read = { stored }
        ClusterRecordKeys.write = { stored = it }
        ClusterRecordKeys.onChanged = { changes++ }
        ClusterRecordKeys.forgetForTests()
    }

    @AfterTest
    fun tearDown() {
        ClusterRecordKeys.read = savedRead
        ClusterRecordKeys.write = savedWrite
        ClusterRecordKeys.onChanged = savedChanged
        ClusterRecordKeys.forgetForTests()
        honor.db.close(); mac.db.close()
    }

    private suspend fun fromHonor(key: ClusterRecordKey) = ClusterKeyHandover.sealed(honor.book, key, "honor", "mac")
    private suspend fun atMac(text: String) = ClusterKeyHandover.fromSender(mac.book, text, "honor", "mac")
    private fun protectedKey(epoch: Int = 2) = ClusterRecordKey.generate(epoch, postQuantum = true)

    @Test
    fun aMemberWithoutASecretStillGetsTheOldKeyButNeverAProtectedOne() = runBlocking<Unit> {
        val old = ClusterRecordKey.generate()
        assertEquals(old.id, atMac(fromHonor(old))!!.id)
        assertEquals("", fromHonor(protectedKey()))
    }

    @Test
    fun aMemberWithASecretGetsEveryKeyUnderIt() = runBlocking<Unit> {
        agree(honor, mac)
        val key = protectedKey()
        val sent = fromHonor(key)
        assertNotNull(PairLock.secretIdOf(sent))
        val taken = atMac(sent)!!
        assertEquals(key.id, taken.id)
        assertTrue(taken.postQuantum)
        assertNotNull(PairLock.secretIdOf(fromHonor(ClusterRecordKey.generate())))
    }

    @Test
    fun aKeyThatArrivesWithLessProtectionThanItShouldIsRefused() = runBlocking<Unit> {
        assertNull(atMac(protectedKey().toJson()))
        agree(honor, mac)
        assertNull(atMac(ClusterRecordKey.generate().toJson()))
        assertNull(atMac(mac.seal("x")!!))
        assertNull(atMac("v3."))
        assertNull(atMac(""))
    }

    @Test
    fun aProtectedKeyBeatsAnyOlderOneAndStaysProtectedThroughARemoval() {
        val protected = protectedKey(epoch = 2)
        assertTrue(protected.beats(ClusterRecordKey.generate(9)))
        assertFalse(ClusterRecordKey.generate(9).beats(protected))
        assertTrue(protectedKey(epoch = 3).beats(protected))
        assertTrue(protected.withChainSeq(4L).postQuantum)
        assertTrue(ClusterRecordKey.fromJson(protected.toJson())!!.postQuantum)
        assertFalse(ClusterRecordKey.fromJson(ClusterRecordKey.generate().toJson())!!.postQuantum)
        ClusterRecordKeys.adopt(protected)
        ClusterRecordKeys.rotate(chainSeq = 7L)
        assertTrue(ClusterRecordKeys.current()!!.postQuantum)
        assertEquals(3, ClusterRecordKeys.current()!!.epoch)
    }

    private fun entity(id: String, docker: Boolean = false) = PairedDeviceEntity(
        deviceId = id, deviceName = id, lastKnownIp = "192.168.1.20", port = 8080, publicKeyHash = "h", publicKey = "key-$id",
        rootPath = "/", clientVersion = if (docker) "docker" else "0.24.3"
    )

    private fun renewal(side: PairSide, vararg devices: PairedDeviceEntity) = ClusterKeyRenewal(
        side.id, chain = { side.seed.log.view().state }, devices = { devices.toList() }, agreed = side.book::agreed
    )

    @Test
    fun theLowestMemberMakesANewKeyOnceEveryMemberHasASecret() = runBlocking<Unit> {
        val old = ClusterRecordKeys.ensure()!!
        val renewal = renewal(honor, entity("mac"))
        renewal.check()
        assertEquals(old.id, ClusterRecordKeys.current()!!.id)
        agree(honor, mac)
        renewal.check()
        val renewed = ClusterRecordKeys.current()!!
        assertNotEquals(old.id, renewed.id)
        assertTrue(renewed.postQuantum && renewed.beats(old))
        assertEquals(honor.seed.log.view().state.seq, renewed.chainSeq)
        assertEquals(1, changes)
        renewal.check()
        assertEquals(renewed.id, ClusterRecordKeys.current()!!.id)
    }

    @Test
    fun theOtherMembersLeaveItToTheLowestOne() = runBlocking<Unit> {
        val old = ClusterRecordKeys.ensure()!!
        agree(honor, mac)
        renewal(mac, entity("honor")).check()
        assertEquals(old.id, ClusterRecordKeys.current()!!.id)
    }

    @Test
    fun aMemberWithoutASecretHoldsTheRenewalBackButABackupNodeDoesNot() = runBlocking<Unit> {
        val old = ClusterRecordKeys.ensure()!!
        agree(honor, mac)
        honor.seed.admit("node")
        renewal(honor, entity("mac")).check()
        assertEquals(old.id, ClusterRecordKeys.current()!!.id, "a member this device does not know yet")
        renewal(honor, entity("mac"), entity("node")).check()
        assertEquals(old.id, ClusterRecordKeys.current()!!.id)
        renewal(honor, entity("mac"), entity("node", docker = true)).check()
        assertTrue(ClusterRecordKeys.current()!!.postQuantum)
    }

    @Test
    fun aDeviceAloneOrWithoutAKeyMakesNone() = runBlocking<Unit> {
        agree(honor, mac)
        renewal(honor, entity("mac")).check()
        assertNull(ClusterRecordKeys.current())
        ClusterRecordKeys.ensure()
        honor.remove()
        val afterRemoval = ClusterRecordKeys.current()!!.id
        renewal(honor).check()
        assertEquals(afterRemoval, ClusterRecordKeys.current()!!.id)
    }

    @Test
    fun aMemberThatMayNotHaveTheProtectedKeyIsNotAskedOverAndOver() = runBlocking<Unit> {
        ClusterRecordKeys.adopt(protectedKey())
        var asked = 0
        val sync = ClusterKeySync(
            online = { setOf("mac") }, devices = { listOf(entity("mac")) }, chain = { honor.seed.log.view().state },
            exchange = { asked++; "" }, hasSecret = honor.book::agreed, now = { clock }
        )
        sync.syncOnce()
        assertEquals(0, asked)
        agree(honor, mac)
        sync.syncOnce()
        assertEquals(1, asked)
    }
}
