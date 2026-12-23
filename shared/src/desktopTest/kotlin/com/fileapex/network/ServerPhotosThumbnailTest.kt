package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.platform.StorageVolume
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The iPhone Media drive has no files on disk: a peer still gets each item's thumbnail, from the Photos library. */
class ServerPhotosThumbnailTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var home: File
    private lateinit var media: File
    private lateinit var outside: File
    private val asked = mutableListOf<Pair<String, Int>>()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)

    @Before
    fun start() {
        val base = Files.createTempDirectory("fileapex-photos-thumb").toFile()
        home = File(base, "home").also { it.mkdirs() }
        media = File(base, "PhotosLibrary").also { it.mkdirs() }
        outside = File(base, "outside").also { it.mkdirs() }
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" },
                sharedVolumes = { listOf(StorageVolume(media.absolutePath, "Media", isHome = false, totalBytes = 0, freeBytes = 0)) },
                photosThumbnail = { path, edge ->
                    asked += path to edge
                    if (path.endsWith("IMG_0001.HEIC")) jpeg else null
                }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        peer.stop()
        home.parentFile.deleteRecursively()
    }

    private fun thumbnail(path: String, edge: Int = 200): Pair<Int, ByteArray> {
        val connection = peer.connection("/api/v1/files/thumbnail?edge=$edge&path=" + URLEncoder.encode(path, "UTF-8"))
        return try {
            val code = connection.responseCode
            code to if (code == 200) connection.inputStream.readBytes() else ByteArray(0)
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun aPhotosItemGetsItsThumbnailFromThePhotosLibraryThoughNoFileExists() {
        val path = File(media, "All Photos/IMG_0001.HEIC").absolutePath
        val (code, body) = thumbnail(path)
        assertEquals(200, code)
        assertArrayEquals(jpeg, body)
        assertEquals(listOf(path to 200), asked)
    }

    @Test
    fun theRequestedEdgeIsClampedBeforePhotosIsAsked() {
        thumbnail(File(media, "All Photos/IMG_0001.HEIC").absolutePath, edge = 5000)
        assertEquals(listOf(com.fileapex.domain.preview.RemoteThumbnailPolicy.MAX_EDGE), asked.map { it.second })
    }

    @Test
    fun aPathOutsideTheSharedDrivesIsRefusedBeforePhotosIsAsked() {
        val (code, _) = thumbnail(File(outside, "IMG_0001.HEIC").absolutePath)
        assertEquals(403, code)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun aPathThatIsNoPhotosItemAndNoFileIsNotFound() {
        val (code, _) = thumbnail(File(media, "All Photos/missing.jpg").absolutePath)
        assertEquals(404, code)
    }
}
