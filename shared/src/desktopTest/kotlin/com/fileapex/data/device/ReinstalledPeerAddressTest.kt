package com.fileapex.data.device

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.domain.peer.PeerNodeState
import com.fileapex.security.tls.PeerTlsRoutes
import com.fileapex.util.TimeUtils
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A reinstalled phone comes back with a new id and key, the same name and the same address, while its old entry is still
 * on the roster. An address leads to one device, or the pinned route is made with the old key and the new one is refused.
 */
class ReinstalledPeerAddressTest {
    private val address = "192.168.1.87"
    private val oldId = "fx-" + "1".repeat(32)
    private val newId = "fx-" + "2".repeat(32)
    private val oldPin = "a".repeat(64)
    private val newPin = "b".repeat(64)
    private lateinit var db: FileApexDatabase
    private lateinit var repo: DeviceRepository

    @Before
    fun setUp() {
        val file = File.createTempFile("reinstalled", ".db").also { it.deleteOnExit() }
        db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        repo = DeviceRepository(db.deviceDao(), { LocalDeviceRef("self", emptySet()) }, pins = RoomTlsPinStore(db.tlsPinDao()))
        PeerTlsRoutes.update(emptyList())
    }

    @After
    fun tearDown() {
        PeerTlsRoutes.update(emptyList())
        db.close()
    }

    private suspend fun pair(id: String, pin: String, ip: String = address, keyHash: String = "") {
        repo.adoptFromPairing(PairedDeviceEntity(deviceId = id, deviceName = "HONOR", lastKnownIp = ip, port = 8080, publicKeyHash = keyHash, rootPath = "/"))
        repo.recordTlsPin(id, pin, 8081, rejoin = true)
    }

    private suspend fun routedTo(ip: String = address): String? {
        PeerTlsRoutes.update(repo.listDevices())
        return PeerTlsRoutes.lookup(ip, 8080)?.deviceId
    }

    private suspend fun addressOf(id: String) = repo.getDevice(id)?.lastKnownIp

    private fun profile(id: String, ip: String = address) =
        PeerNodeState(deviceId = id, deviceName = "HONOR", ipAddress = ip, port = 8080, tlsPort = 8081)

    /** Two rows at one address, as a database written by an earlier version has them. */
    private suspend fun bothAtTheAddress() {
        pair(oldId, oldPin, keyHash = "old")
        pair(newId, newPin, ip = "192.168.1.88", keyHash = "new")
        db.deviceDao().updateEndpoint(newId, address, 8080)
        assertEquals(listOf(address, address), listOf(addressOf(oldId), addressOf(newId)))
    }

    @Test
    fun pairingInPersonGivesTheAddressToTheDeviceThatPaired(): Unit = runBlocking {
        for ((first, second) in listOf(oldId to newId, newId to oldId)) {
            pair(first, if (first == oldId) oldPin else newPin)
            pair(second, if (second == oldId) oldPin else newPin)
            assertEquals(second, routedTo())
            assertEquals("", addressOf(first))
        }
    }

    @Test
    fun theOldEntryStaysAMemberWithItsKeyAndIsNotMergedByName(): Unit = runBlocking {
        pair(oldId, oldPin, keyHash = "old")
        pair(newId, newPin)
        assertEquals(setOf(oldId, newId), repo.listDevices().map { it.deviceId }.toSet())
        repo.reconcileDuplicateEndpoints()
        assertEquals(setOf(oldId, newId), repo.listDevices().map { it.deviceId }.toSet())
        assertEquals(oldPin, repo.getDevice(oldId)?.tlsPin)
        assertEquals(newPin, repo.getDevice(newId)?.tlsPin)
    }

    @Test
    fun aRelayedCopyDoesNotGiveTheOldEntryItsAddressBack(): Unit = runBlocking {
        pair(oldId, oldPin, keyHash = "old")
        pair(newId, newPin, keyHash = "new")
        repo.applyChainProfile(profile(oldId), ownProfile = false)
        assertEquals("a profile another member passed on", "", addressOf(oldId))
        repo.applyPeerNodeState(profile(oldId))
        assertEquals("a state that was not fetched from the device", "", addressOf(oldId))
        repo.applyCloudSeed(repo.getDevice(oldId)!!.copy(lastKnownIp = address), 0L, 2, TimeUtils.now())
        assertEquals("a cloud record", "", addressOf(oldId))
        assertEquals(newId, routedTo())
    }

    @Test
    fun aRelayedCopyStillFillsAFreeAddress(): Unit = runBlocking {
        pair(oldId, oldPin, keyHash = "old")
        pair(newId, newPin, keyHash = "new")
        repo.applyChainProfile(profile(oldId, ip = "192.168.1.90"), ownProfile = false)
        assertEquals("192.168.1.90", addressOf(oldId))
        assertEquals(oldId, routedTo("192.168.1.90"))
    }

    /** Another member of the cluster never pairs with the reinstalled phone, it learns of it from the chain. */
    @Test
    fun theDevicesOwnProfileMovesTheAddressOnTheOtherMembers(): Unit = runBlocking {
        bothAtTheAddress()
        repo.applyChainProfile(profile(newId), ownProfile = true)
        assertEquals("", addressOf(oldId))
        assertEquals(newId, routedTo())
    }

    @Test
    fun onlyAProvenContactMovesTheAddress(): Unit = runBlocking {
        bothAtTheAddress()
        repo.touchPeerLastSeen(newId, address, 8080)
        assertEquals("an announcement proves nothing", address, addressOf(oldId))
        repo.touchPeerLastSeen(newId, address, 8080, proven = true)
        assertEquals("", addressOf(oldId))
        assertEquals(newId, routedTo())
    }

    @Test
    fun devicesAtOtherAddressesAndPortsKeepTheirs(): Unit = runBlocking {
        pair(oldId, oldPin, ip = "192.168.1.20", keyHash = "old")
        pair(newId, newPin, keyHash = "new")
        assertEquals("192.168.1.20", addressOf(oldId))
        db.deviceDao().updateEndpoint(oldId, address, 9090)
        repo.touchPeerLastSeen(newId, address, 8080, proven = true)
        assertEquals("another port on the same computer is another device", address, addressOf(oldId))
    }

    @Test
    fun removingTheOldEntryLeavesTheNewOneReachable(): Unit = runBlocking {
        pair(oldId, oldPin, keyHash = "old")
        pair(newId, newPin, keyHash = "new")
        assertTrue(repo.removePermanently(oldId))
        assertNull(repo.getDevice(oldId))
        assertFalse(repo.isDeviceIdRevoked(newId))
        assertEquals(newId, routedTo())
    }

    @Test
    fun anIdThatComesFromAKeyIsNeverMatchedByName() {
        fun row(id: String, ip: String) = PairedDeviceEntity(deviceId = id, deviceName = "HONOR", lastKnownIp = ip, port = 8080, publicKeyHash = "", rootPath = "/")
        assertFalse(RosterMerge.areAliases(row(oldId, ""), row(newId, address)))
        assertFalse("an older id with the same name", RosterMerge.areAliases(row("legacy", ""), row(newId, address)))
        assertTrue("two older ids keep the rule", RosterMerge.areAliases(row("one", ""), row("two", address)))
    }
}
