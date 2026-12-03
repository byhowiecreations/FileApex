package com.fileapex.domain.peer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.db.isDockerNode
import com.fileapex.presentation.DeviceListRow
import com.fileapex.ui.adaptive.simple.SimpleDeviceDetailsPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Is this a Docker node" has one owner, [DockerNode]; the roster row, the wire state and the list row all answer through it. */
class DockerNodeTest {
    private val docker = listOf("docker", " Docker ", "DOCKER")
    private val others = listOf("0.21.14", "", "  ", "dockerized")

    private fun entity(client: String) = PairedDeviceEntity(
        deviceId = "d", deviceName = "n", lastKnownIp = "10.0.0.5", port = 8080, publicKeyHash = "", rootPath = "/", clientVersion = client
    )

    private fun row(app: String?, shown: String? = null) =
        DeviceListRow(deviceId = "d", deviceName = "n", online = true, appVersion = app, displayVersion = shown)

    @Test
    fun theOwnerRecognisesTheMarkerWhateverTheCaseOrPadding() {
        docker.forEach { assertTrue(it, DockerNode.isClientVersion(it)) }
        others.forEach { assertFalse(it, DockerNode.isClientVersion(it)) }
        assertFalse(DockerNode.isClientVersion(null))
    }

    @Test
    fun everyAskerGivesTheOwnersAnswer() {
        (docker + others).forEach { client ->
            val expected = DockerNode.isClientVersion(client)
            assertEquals(client, expected, entity(client).isDockerNode())
            assertEquals(client, !expected, publishesPresence(client))
            assertEquals(client, !expected, PeerNodeState(deviceId = "d", deviceName = "n", port = 8080, clientVersion = client).publishesPresence())
            assertEquals(client, expected, row(client).isDocker)
            assertEquals(client, expected, SimpleDeviceDetailsPolicy.isDocker(row(client)))
        }
    }

    @Test
    fun theVersionALineShowsIsTheRealOneAndNeverTheMarker() {
        assertEquals("0.21.14", row("docker", "0.21.14").shownVersion)
        assertNull(row("docker").shownVersion)
        assertNull(row("docker", "  ").shownVersion)
        assertEquals("0.21.11", row("0.21.11").shownVersion)
        assertNull(row(null).shownVersion)
        assertNull(row("").shownVersion)
    }

    @Test
    fun noSharedSourceComparesTheMarkerTextOutsideTheOwner() {
        val offenders = File("src/commonMain/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "PeerNodeState.kt" }
            .filter { Regex("""equals\(\s*"docker"""").containsMatchIn(it.readText()) }
            .map { it.name }.toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
