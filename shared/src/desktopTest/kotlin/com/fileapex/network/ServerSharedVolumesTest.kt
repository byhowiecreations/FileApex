package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.platform.StorageVolume
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A drive the device reports is browsable and writable like the home folder, and nothing else outside the home folder is. */
class ServerSharedVolumesTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var home: File
    private lateinit var drive: File
    private lateinit var outside: File
    private var reported: List<StorageVolume> = emptyList()

    private fun volume(dir: File) = StorageVolume(dir.absolutePath, "Backup", isHome = false, totalBytes = 1000, freeBytes = 500)

    @Before
    fun start() {
        val base = Files.createTempDirectory("fileapex-volumes").toFile()
        home = File(base, "home").also { it.mkdirs() }
        drive = File(base, "drive").also { it.mkdirs() }
        outside = File(base, "outside").also { it.mkdirs() }
        File(drive, "photo.txt").writeText("x")
        File(outside, "secret.txt").writeText("s")
        reported = listOf(volume(drive))
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" },
                sharedVolumes = { reported }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        peer.stop()
        home.parentFile.deleteRecursively()
    }

    private fun listCode(path: String): Int {
        val connection = peer.connection("/api/v1/files/list?path=" + URLEncoder.encode(path, "UTF-8"))
        return try {
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private fun server(): FileApexServer = FileApexServer(
        isDeviceRevoked = { _, _ -> false },
        port = 0,
        identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = home.absolutePath, sharePort = 0) },
        sharedVolumes = { reported }
    )

    @Test
    fun aReportedDriveCanBeListed() {
        assertEquals(200, listCode(drive.absolutePath))
        assertEquals(200, listCode(File(drive, "photo.txt").parent))
    }

    @Test
    fun aFolderThatIsNotHomeOrAReportedDriveIsRefused() {
        assertEquals(403, listCode(outside.absolutePath))
    }

    @Test
    fun climbingOutOfADriveIsRefused() {
        assertEquals(403, listCode(drive.absolutePath + "/../outside"))
    }

    @Test
    fun aLinkInsideADriveThatLeadsOutIsRefused() {
        Files.createSymbolicLink(File(drive, "link").toPath(), outside.toPath())
        assertEquals(403, listCode(File(drive, "link").absolutePath))
    }

    @Test
    fun aDriveStopsBeingReachableTheMomentItIsNoLongerReported() {
        assertEquals(200, listCode(drive.absolutePath))
        reported = emptyList()
        assertEquals(403, listCode(drive.absolutePath))
    }

    @Test
    fun theVolumesRouteListsTheReportedDrives() {
        val connection = peer.connection("/api/v1/files/volumes")
        val body = try {
            assertEquals(200, connection.responseCode)
            connection.inputStream.bufferedReader().readText()
        } finally {
            connection.disconnect()
        }
        assertTrue(body.contains(drive.absolutePath.replace("\\", "\\\\")))
        assertTrue(body.contains("\"label\":\"Backup\""))
    }

    @Test
    fun filesInsideADriveCanBeDeletedButNotTheDriveItself() {
        val server = server()
        assertTrue(server.isDeletablePath(File(drive, "photo.txt").absolutePath))
        assertFalse(server.isDeletablePath(drive.absolutePath))
        assertFalse(server.isDeletablePath(outside.absolutePath + "/secret.txt"))
    }
}
