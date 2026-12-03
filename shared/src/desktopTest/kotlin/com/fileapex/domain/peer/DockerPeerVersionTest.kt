package com.fileapex.domain.peer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.realVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Docker node keeps the client version "docker" on the wire; its real version is stored on the roster row. */
class DockerPeerVersionTest {
    private fun docker(app: String) =
        PeerNodeState(deviceId = "omv", deviceName = "Docker OMV", port = 8080, clientVersion = "docker", appVersion = app)

    private fun row(client: String, app: String = "") = PairedDeviceEntity(
        deviceId = "omv", deviceName = "Docker OMV", lastKnownIp = "10.0.0.5", port = 8080, publicKeyHash = "", rootPath = "/",
        clientVersion = client, appVersion = app
    )

    @Test
    fun theRealVersionIsStoredAndTheNodeStaysADockerNode() {
        val entity = PeerNodeStateMapper.toEntity(docker("0.21.14"))
        assertEquals("0.21.14", entity.appVersion)
        assertEquals("docker", entity.clientVersion)
        assertTrue(entity.clientVersion.equals("docker", ignoreCase = true))
    }

    @Test
    fun aReplyWithoutAVersionKeepsTheStoredOne() {
        assertEquals("0.21.10", PeerNodeStateMapper.toEntity(docker(""), row("docker", "0.21.10")).appVersion)
    }

    @Test
    fun aNewerReplyReplacesTheStoredVersion() {
        assertEquals("0.21.14", PeerNodeStateMapper.toEntity(docker("0.21.14"), row("docker", "0.21.10")).appVersion)
    }

    @Test
    fun theRealVersionOfADockerNodeIsItsAppVersionAndOthersUseTheClientVersion() {
        assertEquals("0.21.14", row("docker", "0.21.14").realVersion)
        assertEquals("", row("docker").realVersion)
        assertEquals("0.21.11", row("0.21.11", "9.9.9").realVersion)
    }
}
