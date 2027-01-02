package com.fileapex.network

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.transfer.LocalTransferTree
import com.fileapex.domain.transfer.MultiCopyBroadcastEngine
import com.fileapex.domain.transfer.MultiCopyDestination
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.io.arrivedAt
import com.fileapex.iroh.IrohBridgePorts
import com.fileapex.util.TestPorts
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A file that arrives from a paired device keeps the date it had there, whichever way it came. */
class OriginalDateTest {
    @get:Rule val temp = TemporaryFolder()

    private class Peer(val server: FileApexServer, val bridge: IrohStyleBridge, val root: File) { val port get() = bridge.port }

    private val taken = 1_500_000_000_000L
    private val host = "127.0.0.1"
    private val peers = mutableListOf<Peer>()
    private val client = FileApexClient(localDeviceId = { "self-test" })
    private val service = FileTransferService(client = client)
    private val startedAt = System.currentTimeMillis() - 5_000

    @After fun stop() {
        TransferClipboard.clear()
        peers.forEach { it.bridge.close(); it.server.stop() }
        IrohBridgePorts.clear()
    }

    private fun peer(): Peer {
        val root = temp.newFolder().canonicalFile
        val port = TestPorts.next()
        val bridgePort = TestPorts.next()
        val server = FileApexServer(
            isDeviceRevoked = { _, _ -> false }, port = port, bridgePort = bridgePort,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Peer", rootPath = root.path, sharePort = port) },
            isRosterMember = { true }
        ).also { it.start() }
        val bridge = IrohStyleBridge(bridgePort, "self-test")
        IrohBridgePorts.add(bridge.port)
        return Peer(server, bridge, root).also { peers += it }
    }

    private fun file(dir: File, name: String, size: Long = 3_000, date: Long = taken) = File(dir, name).apply {
        parentFile.mkdirs()
        RandomAccessFile(this, "rw").use { it.setLength(size) }
        setLastModified(date)
    }

    private fun upload(peer: Peer, source: File, name: String = source.name, backup: Boolean = false, tx: String = "tx-$name") = runBlocking {
        client.uploads.uploadFromLocal(host, peer.port, source.path, File(peer.root, name).path, transactionId = tx, backup = backup)
        File(peer.root, name)
    }

    @Test fun aSentFileKeepsItsDateInOnePieceInSegmentsAndAsABackup() {
        val peer = peer()
        val dir = temp.newFolder()
        assertEquals(taken, upload(peer, file(dir, "small.jpg")).lastModified())
        val large = upload(peer, file(dir, "large.mov", TransferRuntime.LARGE_FILE_THRESHOLD_BYTES + 1))
        assertEquals(TransferRuntime.LARGE_FILE_THRESHOLD_BYTES + 1, large.length())
        assertEquals(taken, large.lastModified())
        file(peer.root, "b.txt", 10, date = taken + 60_000)
        assertEquals("a backup replaces the older copy", taken, upload(peer, file(dir, "b.txt", 20), backup = true).lastModified())
        assertTrue("the time it came is still known", File(peer.root, "small.jpg").arrivedAt() >= startedAt)
    }

    @Test fun aPartThatOnlyHadToBeCheckedKeepsTheDateToo() {
        val peer = peer()
        val source = file(temp.newFolder(), "x.bin")
        val target = File(peer.root, "x.bin")
        File(SocketFileStreamer.partPathFor(target.path, "tx-x")).writeBytes(source.readBytes())
        assertEquals(taken, upload(peer, source, tx = "tx-x").lastModified())
    }

    @Test fun aDateThatCannotBeRightIsLeftOut() {
        val peer = peer()
        val dir = temp.newFolder()
        val future = System.currentTimeMillis() + 10 * 86_400_000L
        val arrived = upload(peer, file(dir, "future.bin", date = future)).lastModified()
        assertTrue(arrived in startedAt..System.currentTimeMillis() + 1_000)
        assertTrue(upload(peer, file(dir, "zero.bin", date = 0L)).lastModified() >= startedAt)
    }

    @Test fun aDownloadedFileAndAFolderKeepTheirDates() = runBlocking {
        val peer = peer()
        file(peer.root, "a.jpg")
        file(peer.root, "trip/day/b.jpg", date = taken + 1_000)
        val into = temp.newFolder().canonicalFile
        service.downloadRemoteToDownloads(host, peer.port, client.listFiles(host, peer.port, peer.root.path), into.path)
        assertEquals(taken, File(into, "a.jpg").lastModified())
        assertEquals(taken + 1_000, File(into, "trip/day/b.jpg").lastModified())
    }

    private fun item(file: File) = RemoteFileItem(file.name, file.path, file.length(), file.lastModified(), file.isDirectory, "")

    @Test fun copyAndPasteKeepsTheDateHereThereAndInBetween() = runBlocking {
        val peer = peer()
        val other = peer()
        val identity = LocalIdentity(deviceId = "me", deviceName = "Me", rootPath = "/", sharePort = 1)
        val here = file(temp.newFolder(), "here.txt")
        service.copyLocalFiles(identity, listOf(item(here)), host)
        val into = temp.newFolder().canonicalFile
        service.pasteIntoLocal(into.path)
        assertEquals(taken, File(into, "here.txt").lastModified())
        service.pasteIntoRemote(host, peer.port, peer.root.path)
        assertEquals(taken, File(peer.root, "here.txt").lastModified())

        file(peer.root, "set/in.txt")
        service.copyRemoteFiles("p", "Peer", host, peer.port, client.listFiles(host, peer.port, peer.root.path))
        service.pasteIntoRemote(host, other.port, other.root.path)
        assertEquals(taken, File(other.root, "here.txt").lastModified())
        assertEquals(taken, File(other.root, "set/in.txt").lastModified())
        service.pasteIntoLocal(temp.newFolder("fresh").path)
        assertEquals(taken, File(temp.root, "fresh/set/in.txt").lastModified())
    }

    /** An iPhone library picture has no file until it is exported, also when it is pasted into another device. */
    @Test fun aLibraryPicturePastedIntoAnotherDeviceIsExportedFirst() = runBlocking {
        val peer = peer()
        val photo = File(temp.newFolder(), "IMG_0001.txt")
        val exporting = FileTransferService(client = client, prepareLocalFile = { if (it == photo.path) file(photo.parentFile, photo.name) })
        exporting.copyLocalFiles(LocalIdentity(deviceId = "me", deviceName = "Me", rootPath = "/", sharePort = 1), listOf(item(photo)), host)
        exporting.pasteIntoRemote(host, peer.port, peer.root.path)
        assertEquals(taken, File(peer.root, photo.name).lastModified())
    }

    @Test fun oneSendToSeveralDevicesKeepsTheDateOnAll() = runBlocking {
        val source = peer()
        val first = peer()
        val second = peer()
        val original = file(source.root, "p.jpg")
        val remote = MultiCopySource.Remote("p.jpg", original.length(), original.path, host, source.port, modifiedEpochMs = original.lastModified())
        val here = File(temp.newFolder(), "p.jpg")
        fun on(id: String, peer: Peer, name: String) = MultiCopyDestination.RemoteDevice(id, id, host, peer.port, File(peer.root, name).path)
        val engine = MultiCopyBroadcastEngine(client)
        engine.broadcast(listOf(remote), listOf(on("1", first, "p.jpg"), on("2", second, "p.jpg"), MultiCopyDestination.LocalDevice("me", "me", here.path)))
        engine.broadcast(listOf(remote), listOf(on("1", first, "alone.jpg")))
        val local = LocalTransferTree.expandAbsolutePaths(listOf(file(temp.newFolder(), "l.txt").path)).single()
        engine.broadcast(listOf(local), listOf(on("1", first, "l.txt")))
        for (file in listOf(File(first.root, "p.jpg"), File(second.root, "p.jpg"), here, File(first.root, "alone.jpg"), File(first.root, "l.txt"))) {
            assertEquals(file.path, taken, file.lastModified())
        }
    }
}
