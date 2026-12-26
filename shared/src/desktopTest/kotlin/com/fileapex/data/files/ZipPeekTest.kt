package com.fileapex.data.files

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.network.FileApexClient
import com.fileapex.network.FileApexServer
import com.fileapex.network.PinnedPeerFixture
import com.fileapex.platform.ArchiveRefusedException
import com.fileapex.platform.ZipExtractLimits
import com.fileapex.util.TestPorts
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** One file comes out of an archive without reading the rest, whole and checked, and never outside the chosen folder. */
class ZipPeekTest {
    @get:Rule val tmp = TemporaryFolder()

    private val photo = Random(1).nextBytes(300_000)
    private val out by lazy { tmp.newFolder("out") }

    private fun zip(name: String = "a.zip", comment: String = "", fill: ZipOutputStream.() -> Unit): File =
        File(tmp.root, name).also { file -> ZipOutputStream(file.outputStream()).use { it.setComment(comment); it.fill() } }

    private fun ZipOutputStream.add(path: String, data: ByteArray, stored: Boolean = false) {
        val entry = ZipEntry(path)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = data.size.toLong()
            entry.crc = CRC32().apply { update(data) }.value
        }
        putNextEntry(entry)
        write(data)
        closeEntry()
    }

    private fun sample() = zip(comment = "a comment at the end") {
        add("readme.txt", "hello".toByteArray())
        add("trip/day 1/photo.jpg", photo)
        add("trip/stored.bin", photo, stored = true)
        putNextEntry(ZipEntry("empty/")); closeEntry()
    }

    private fun list(file: File) = runBlocking { ZipPeek.list(LocalZipSource(file.path)) }
    private fun take(file: File, path: String, limits: ZipExtractLimits = ZipExtractLimits()) = runBlocking {
        val source = LocalZipSource(file.path)
        ZipPeek.takeOut(source, ZipPeek.list(source).first { it.path == path }, out.path, limits)
    }

    @Test fun foldersOpenLikeInAFileManagerAlsoWithoutTheirOwnEntry() {
        val items = list(sample())
        assertEquals(listOf("empty", "trip", "readme.txt"), ZipPeek.childrenOf(items, "").map { it.path })
        assertEquals(listOf("trip/day 1", "trip/stored.bin"), ZipPeek.childrenOf(items, "trip").map { it.path })
        assertEquals(300_000L, ZipPeek.childrenOf(items, "trip/day 1").single().sizeBytes)
        assertTrue(ZipPeek.childrenOf(items, "empty").isEmpty())
    }

    @Test fun aFileComesOutWholeCompressedOrNot() {
        val file = sample()
        assertArrayEquals(photo, File(take(file, "trip/day 1/photo.jpg")).readBytes())
        assertArrayEquals(photo, File(take(file, "trip/stored.bin")).readBytes())
        val again = take(file, "readme.txt")
        assertEquals("nothing is overwritten", "readme (1).txt", File(take(file, "readme.txt")).name)
        assertEquals("hello", File(again).readText())
        assertEquals("no part files stay", 4, out.list()!!.size)
    }

    @Test fun moreFilesThanAnOldZipCanCountAreListed() {
        val file = zip { repeat(66_000) { putNextEntry(ZipEntry("f$it")); closeEntry() } }
        assertEquals(66_000, list(file).size)
    }

    @Test fun aLockedFileIsShownAndRefused() {
        val file = zip { add("secret.txt", "x".toByteArray()) }
        val bytes = file.readBytes()
        val directory = (0..bytes.size - 4).last { bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4b.toByte() && bytes[it + 2] == 1.toByte() && bytes[it + 3] == 2.toByte() }
        bytes[directory + 8] = (bytes[directory + 8].toInt() or 1).toByte()
        file.writeBytes(bytes)
        assertTrue(list(file).single().locked)
        assertTrue(runCatching { take(file, "secret.txt") }.exceptionOrNull() is ArchiveRefusedException)
    }

    @Test fun damageAndBombsLeaveNothingBehind() {
        val damaged = zip("d.zip") { add("s.bin", photo, stored = true) }
        val bytes = damaged.readBytes().also { it[1000] = (it[1000] + 1).toByte() }
        damaged.writeBytes(bytes)
        val bomb = zip("b.zip") { add("zeros.bin", ByteArray(5_000_000)) }
        for ((file, path) in listOf(damaged to "s.bin", bomb to "zeros.bin")) {
            assertTrue(path, runCatching { take(file, path) }.exceptionOrNull() is ArchiveRefusedException)
        }
        assertEquals(emptyList<String>(), out.list()!!.toList())
        val text = File(tmp.root, "t.zip").apply { writeText("not a zip at all, but long enough to hold an end record") }
        assertTrue(runCatching { list(text) }.exceptionOrNull() is ArchiveRefusedException)
    }

    @Test fun aNameThatClimbsOutIsNotOffered() {
        val file = zip { add("../evil.sh", "x".toByteArray()); add("/abs.sh", "x".toByteArray()); add("dir\\win.txt", "x".toByteArray()); add("ok.txt", "x".toByteArray()) }
        assertEquals(listOf("dir/win.txt", "ok.txt"), list(file).map { it.path }.sorted())
    }

    @Test fun onAnotherDeviceOnlyThePartsAskedForAreRead() {
        val home = tmp.newFolder("home")
        val big = zip("big.zip") { add("rest.bin", Random(2).nextBytes(8_000_000), stored = true); add("one.jpg", photo) }
        val file = File(home, "big.zip").also { big.copyTo(it) }
        val peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "fx-server", deviceName = "Server", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" }
            )
        }.also { it.start() }
        val loopbackRoutePort = TestPorts.next()
        IrohBridgePorts.add(loopbackRoutePort)
        try {
            runBlocking {
                val client = FileApexClient(localDeviceId = { "self-test" })
                val source = RemoteZipSource("127.0.0.1", peer.httpPort, file.path, file.length(), client.downloads)
                var read = 0L
                val counted = object : ZipSource {
                    override val sizeBytes = source.sizeBytes
                    override suspend fun stream(offset: Long, length: Long, onChunk: suspend (ByteArray, Int) -> Unit) =
                        source.stream(offset, length) { chunk, count -> read += count; onChunk(chunk, count) }
                }
                val item = ZipPeek.list(counted).first { it.path == "one.jpg" }
                assertArrayEquals(photo, File(ZipPeek.takeOut(counted, item, out.path)).readBytes())
                assertTrue("read $read bytes", read < 500_000)
            }
        } finally {
            IrohBridgePorts.remove(loopbackRoutePort)
            peer.stop()
        }
    }
}
