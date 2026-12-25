package com.fileapex.domain.browse

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.network.FileApexClient
import com.fileapex.network.FileApexServer
import com.fileapex.network.PinnedPeerFixture
import com.fileapex.platform.StorageVolume
import com.fileapex.presentation.BrowseTarget
import com.fileapex.util.TestPorts
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Another device browsing an iPhone sees its albums where the iPhone itself shows them: beside the app's own folders. */
class PeerAlbumsAtTheTopTest {
    private lateinit var base: File
    private lateinit var home: File
    private lateinit var library: File
    private lateinit var peer: PinnedPeerFixture
    private lateinit var browser: BrowserCoordinator
    private val loopbackRoutePort = TestPorts.next()
    private var reported: List<StorageVolume> = emptyList()

    private fun volume(isPhotoLibrary: Boolean) =
        StorageVolume(library.path, "Media", isHome = false, totalBytes = 0, freeBytes = -1, isPhotoLibrary = isPhotoLibrary)

    @Before
    fun setUp() {
        base = Files.createTempDirectory("fileapex-peer-albums").toFile().canonicalFile
        home = File(base, "home").also { File(it, "Work").mkdirs(); File(it, "a.txt").writeText("a") }
        library = File(base, "PhotosLibrary").also { File(it, "Photos").mkdirs(); File(it, "Videos").mkdirs() }
        reported = listOf(volume(isPhotoLibrary = true))
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "phone", deviceName = "Phone", rootPath = home.path, sharePort = port) },
                isRosterMember = { it == "self-test" },
                sharedVolumes = { reported }
            )
        }.also { it.start() }
        IrohBridgePorts.add(loopbackRoutePort)
        browser = BrowserCoordinator(
            BrowseTarget.Remote("phone", "Phone", "127.0.0.1", peer.httpPort, home.path),
            FileTransferService(client = FileApexClient(localDeviceId = { "self-test" }))
        )
    }

    @After
    fun tearDown() {
        browser.close()
        IrohBridgePorts.remove(loopbackRoutePort)
        peer.stop()
        base.deleteRecursively()
    }

    private fun top(force: Boolean = false) = runBlocking { browser.listAt(home.path, force) }

    @Test
    fun theTopOfTheIphoneListsItsAlbumsBesideItsFolders() {
        assertEquals(listOf("Photos", "Videos", "Work"), top().directories.map { it.name })
        assertEquals(listOf("a.txt"), top().files.map { it.name })
    }

    @Test
    fun leavingAnAlbumGoesBackToTheTop() {
        top()
        val album = File(library, "Videos").path
        assertEquals(browser.normalizePath(album), browser.resolveWithinRoot(album))
        assertEquals(browser.browseRoot, browser.parentWithinRoot(album))
    }

    @Test
    fun albumsOfTheIphoneAreNeverChangedFromHere() {
        top()
        assertTrue(browser.isInPhotos(File(library, "Videos").path))
        assertFalse(browser.isInPhotos(File(home, "Work").path))
    }

    @Test
    fun aPictureKnowsItsAlbum() {
        top()
        assertEquals("Videos", browser.photosAlbumOf(File(library, "Videos/id-1/clip.mov").path))
        assertEquals("Videos", browser.photosAlbumOf(File(library, "Videos").path))
        assertEquals("", browser.photosAlbumOf(library.path))
        assertEquals(null, browser.photosAlbumOf(File(home, "a.txt").path))
    }

    @Test
    fun anOrdinaryDriveStaysInTheMenuOnly() {
        reported = listOf(volume(isPhotoLibrary = false))
        assertEquals(listOf("Work"), top().directories.map { it.name })
        assertFalse(browser.isInPhotos(File(library, "Videos").path))
    }

    @Test
    fun albumsGoWhenTheIphoneStopsSharingThem() {
        assertEquals(3, top().directories.size)
        reported = emptyList()
        assertEquals(listOf("Work"), top(force = true).directories.map { it.name })
    }

    @Test
    fun theMenuKnowsWhichDriveHoldsTheAlbums() {
        val places = runBlocking { browser.places() }
        assertEquals(listOf(browser.normalizePath(library.path)), places.filter { it.isPhotoLibrary }.map { it.path })
    }
}
