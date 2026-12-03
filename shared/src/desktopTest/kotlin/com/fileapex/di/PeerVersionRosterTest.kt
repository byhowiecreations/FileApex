package com.fileapex.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.domain.peer.PeerNodeState
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/** One owner of a peer's app version: the roster row. A direct reply and a Device Details snapshot both write it. */
class PeerVersionRosterTest {
    private lateinit var db: FileApexDatabase
    private lateinit var repo: DeviceRepository
    private lateinit var effects: RoomChainEffects
    private lateinit var seed: ChainSeed

    @Before
    fun setUp() {
        val file = File.createTempFile("peerversion", ".db").also { it.deleteOnExit() }
        db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        val pins = RoomTlsPinStore(db.tlsPinDao())
        repo = DeviceRepository(db.deviceDao(), { LocalDeviceRef("self", emptySet()) }, pins = pins)
        effects = RoomChainEffects(pins, db.membershipDao())
        seed = ChainSeed(db, selfId = "self")
        runBlocking { seed.start() }
    }

    @After
    fun close() = runCatching { db.close() }.let { }

    private suspend fun member(id: String) {
        seed.admit(id)
        effects.ensureProfile(id)
    }

    private fun docker(app: String) =
        PeerNodeState(deviceId = "omv", deviceName = "Docker OMV", ipAddress = "10.0.0.5", port = 8080, clientVersion = "docker", appVersion = app)

    @Test
    fun aDirectReplyStoresTheRealVersionOfADockerNodeOnTheRow() = runBlocking {
        member("omv")
        repo.applyPeerNodeState(docker("0.21.10"), rosterDeviceId = "omv", observedDirectly = true)
        val row = repo.getDevice("omv")!!
        assertEquals(listOf("docker", "0.21.10"), listOf(row.clientVersion, row.appVersion))
    }

    @Test
    fun theVersionSurvivesAReopenOfTheDatabase() = runBlocking {
        member("omv")
        repo.applyPeerNodeState(docker("0.21.10"), rosterDeviceId = "omv", observedDirectly = true)
        assertEquals("0.21.10", DeviceRepository(db.deviceDao(), { LocalDeviceRef("self", emptySet()) }).getDevice("omv")!!.appVersion)
    }

    @Test
    fun aFreshDetailsSnapshotReplacesTheStoredVersionOfADockerNodeAndTheRowsEmitIt() = runBlocking {
        member("omv")
        repo.applyPeerNodeState(docker("0.21.10"), rosterDeviceId = "omv", observedDirectly = true)
        assertEquals(true, repo.recordPeerVersion("omv", "0.21.14", 246))
        assertEquals("0.21.14", repo.observeDevices().first().single { it.deviceId == "omv" }.appVersion)
        assertEquals("docker", repo.getDevice("omv")!!.clientVersion)
    }

    @Test
    fun aFreshDetailsSnapshotReplacesTheClientVersionOfAnotherDevice() = runBlocking {
        member("phone")
        repo.applyPeerNodeState(PeerNodeState(deviceId = "phone", deviceName = "Honor", port = 8080, clientVersion = "0.21.11", clientVersionCode = 243), rosterDeviceId = "phone", observedDirectly = true)
        assertEquals(true, repo.recordPeerVersion("phone", "0.21.12", 244))
        val row = repo.getDevice("phone")!!
        assertEquals(listOf("0.21.12", 244, ""), listOf(row.clientVersion, row.clientVersionCode, row.appVersion))
    }

    @Test
    fun aSnapshotWithNoVersionChangesNothingAndAnUnknownDeviceIsIgnored() = runBlocking {
        member("omv")
        repo.applyPeerNodeState(docker("0.21.10"), rosterDeviceId = "omv", observedDirectly = true)
        assertFalse(repo.recordPeerVersion("omv", "", 0))
        assertFalse(repo.recordPeerVersion("nobody", "1.0.0", 1))
        assertEquals("0.21.10", repo.getDevice("omv")!!.appVersion)
    }
}
