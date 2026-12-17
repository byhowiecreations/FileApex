package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.platform.ReceiveFolder
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A sender that names `@inbox/<name>` ends up in the folder the owner chose, inside its FileApex folder, with the bytes intact. */
class ServerReceiveFolderTest {
    private lateinit var peer: PinnedPeerFixture
    private lateinit var base: File
    private lateinit var home: File
    private lateinit var chosen: File
    private lateinit var fallback: File
    private var chosenPath = ""
    private var inSubfolder = true

    @Before
    fun start() {
        base = Files.createTempDirectory("fileapex-receive-folder").toFile()
        home = File(base, "home").also { it.mkdirs() }
        chosen = File(base, "chosen").also { it.mkdirs() }
        fallback = File(base, "Downloads").also { it.mkdirs() }
        chosenPath = chosen.absolutePath
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" },
                receiveFolder = { ReceiveFolder.resolve(chosenPath, fallback, inSubfolder).absolutePath }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        peer.stop()
        base.deleteRecursively()
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun upload(target: String, body: ByteArray): Int {
        val encoded = URLEncoder.encode(target, "UTF-8")
        val connection = peer.connection("/api/v1/files/upload?targetPath=$encoded&from=self-test&sha256=${sha256(body)}")
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        return try { connection.responseCode } finally { connection.disconnect() }
    }

    @Test
    fun anInboxUploadLandsInTheChosenFolderUnderFileApex() {
        val data = ByteArray(200_000) { (it % 241).toByte() }
        assertEquals(201, upload("@inbox/photo.bin", data))
        val stored = File(File(chosen, "FileApex"), "photo.bin")
        assertTrue(stored.isFile && data.contentEquals(stored.readBytes()))
        assertTrue(File(fallback, "FileApex").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aSubfolderInTheInboxPathIsCreatedInsideTheChosenFolder() {
        val data = ByteArray(1_000) { 7 }
        assertEquals(201, upload("@inbox/trip/day1.bin", data))
        assertTrue(File(File(chosen, "FileApex"), "trip/day1.bin").isFile)
    }

    @Test
    fun withTheChosenFolderGoneTheFileGoesToTheDownloadsFallback() {
        chosen.deleteRecursively()
        val data = ByteArray(1_000) { 3 }
        assertEquals(201, upload("@inbox/late.bin", data))
        assertTrue(File(File(fallback, "FileApex"), "late.bin").isFile)
    }

    @Test
    fun withTheSubfolderOffAnInboxUploadLandsDirectlyInTheChosenFolder() {
        inSubfolder = false
        val data = ByteArray(1_000) { 5 }
        assertEquals(201, upload("@inbox/direct.bin", data))
        assertTrue(File(chosen, "direct.bin").isFile)
        assertTrue(!File(chosen, "FileApex").exists())
    }
}
