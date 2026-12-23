package com.fileapex.domain.share

import com.fileapex.data.db.PairedDeviceEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ShareSnapshotTest {
    private fun device(
        id: String,
        ip: String = "192.168.1.20",
        port: Int = 8080,
        tlsPort: Int = 8443,
        pin: String = "aa",
        removed: Boolean = false
    ) = PairedDeviceEntity(
        deviceId = id, deviceName = "Name $id", lastKnownIp = ip, port = port, publicKeyHash = "", rootPath = "",
        platform = "Android", isRemoved = removed, tlsPin = pin, tlsPinAlt = "bb", tlsPort = tlsPort
    )

    @Test
    fun theSnapshotRoundTripsWithAwkwardNames() {
        val snapshot = ShareSnapshot("fx-me", listOf(SharePeer("fx-1", "Cliff's \"Honor\" \\ phone", "Android", "10.0.0.5", 8080, 8443, "aa", "bb")))
        assertEquals(snapshot, ShareSnapshots.decode(ShareSnapshots.encode(snapshot)))
    }

    @Test
    fun brokenTextDecodesToNothing() {
        assertNull(ShareSnapshots.decode("not json"))
        assertNull(ShareSnapshots.decode(""))
    }

    @Test
    fun removedDevicesAndDevicesWithoutAnAddressAreLeftOut() {
        val snapshot = ShareSnapshots.of(
            "fx-me",
            listOf(device("fx-1"), device("fx-2", removed = true), device("fx-3", ip = ""), device("fx-4", port = 0))
        )
        assertEquals(listOf("fx-1"), snapshot.peers.map { it.id })
    }

    @Test
    fun theRoutesBuiltFromASnapshotPinTheSamePeersTheAppDials() {
        val peer = ShareSnapshots.of("fx-me", listOf(device("fx-1"))).peers.single()
        val entity = peer.asDevice()
        assertEquals("fx-1", entity.deviceId)
        assertEquals("192.168.1.20", entity.lastKnownIp)
        assertEquals(8080, entity.port)
        assertEquals(8443, entity.tlsPort)
        assertEquals("aa", entity.tlsPin)
        assertEquals("bb", entity.tlsPinAlt)
    }

    @Test
    fun writingReplacesTheFileAndLeavesNoTempFile() {
        val dir = File(System.getProperty("java.io.tmpdir"), "fileapex-snapshot-" + System.nanoTime()).also { it.mkdirs() }
        try {
            val first = ShareSnapshot("fx-me", listOf(SharePeer("fx-1", "One", "Android", "10.0.0.1", 8080, 8443, "aa", "")))
            val second = ShareSnapshot("fx-me", listOf(SharePeer("fx-2", "Two", "macOS", "10.0.0.2", 8080, 8443, "cc", "")))
            ShareSnapshots.write(dir.absolutePath, first)
            ShareSnapshots.write(dir.absolutePath, second)
            assertEquals(second, ShareSnapshots.read(dir.absolutePath))
            assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun readingAFolderWithoutASnapshotGivesNothing() {
        val dir = File(System.getProperty("java.io.tmpdir"), "fileapex-snapshot-empty-" + System.nanoTime()).also { it.mkdirs() }
        try {
            assertNull(ShareSnapshots.read(dir.absolutePath))
        } finally {
            dir.deleteRecursively()
        }
    }
}
