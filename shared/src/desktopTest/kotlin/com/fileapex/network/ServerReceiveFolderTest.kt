package com.fileapex.network

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.settings.BaseAppSettings
import com.fileapex.data.settings.SettingsKvStore
import com.fileapex.di.FileApexServices
import com.fileapex.platform.ReceiveFolder
import com.fileapex.platform.StorageCategory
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
    private class MemoryKvStore : SettingsKvStore {
        private val data = mutableMapOf<String, Any>()
        override fun contains(key: String): Boolean = key in data
        override fun getBoolean(key: String, default: Boolean): Boolean = (data[key] as? Boolean) ?: default
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getString(key: String, default: String): String = (data[key] as? String) ?: default
        override fun putString(key: String, value: String) { data[key] = value }
        override fun getInt(key: String, default: Int): Int = (data[key] as? Int) ?: default
        override fun putInt(key: String, value: Int) { data[key] = value }
        override fun getLong(key: String, default: Long): Long = (data[key] as? Long) ?: default
        override fun putLong(key: String, value: Long) { data[key] = value }
        override fun keys(prefix: String): List<String> = data.keys.filter { it.startsWith(prefix) }
        override fun remove(key: String) { data.remove(key) }
        override fun clear() { data.clear() }
    }

    private lateinit var peer: PinnedPeerFixture
    private lateinit var base: File
    private lateinit var home: File
    private lateinit var chosen: File
    private lateinit var fallback: File
    private var chosenPath = ""
    private var inSubfolder = true
    private lateinit var pictures: File
    private val pin = BaseAppSettings(MemoryKvStore()).pin
    private val sharing get() = FileApexServices.settings.sharing

    @Before
    fun start() {
        base = Files.createTempDirectory("fileapex-receive-folder").toFile()
        home = File(base, "home").also { it.mkdirs() }
        chosen = File(base, "chosen").also { it.mkdirs() }
        fallback = File(base, "Downloads").also { it.mkdirs() }
        pictures = File(base, "pictures").also { it.mkdirs() }
        chosenPath = chosen.absolutePath
        peer = PinnedPeerFixture { port, bridgePort ->
            FileApexServer(
                isDeviceRevoked = { _, _ -> false },
                port = port,
                bridgePort = bridgePort,
                identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = home.absolutePath, sharePort = port) },
                isRosterMember = { it == "self-test" },
                pinSettings = { pin },
                receiveFolder = { ReceiveFolder.resolve(chosenPath, fallback, inSubfolder).absolutePath }
            )
        }.also { it.start() }
    }

    @After
    fun stop() {
        StorageCategory.entries.forEach { sharing.setReceiveTypeFolder(it, "") }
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

    @Test
    fun eachTypeLandsInItsOwnFolderWhoeverSentIt() {
        val videos = File(base, "videos").also { it.mkdirs() }
        sharing.setReceiveTypeFolder(StorageCategory.Images, pictures.absolutePath)
        sharing.setReceiveTypeFolder(StorageCategory.Videos, videos.absolutePath)
        val data = ByteArray(1_000) { 9 }
        assertEquals(201, upload("@inbox/a.jpg", data))
        assertEquals(201, upload("@inbox/b.mp4", data))
        assertEquals(201, upload("@inbox/c.pdf", data))
        assertTrue(File(pictures, "a.jpg").isFile)
        assertTrue(File(videos, "b.mp4").isFile)
        assertTrue(File(chosen, "FileApex/c.pdf").isFile)
    }

    @Test
    fun aTypeFolderTakesFilesWithoutTheBrowsePinLikeTheReceiveFolder() {
        pin.setRequiredEnabled(true)
        pin.setDevicePin("12345678")
        sharing.setReceiveTypeFolder(StorageCategory.Images, pictures.absolutePath)
        assertEquals(201, upload("@inbox/c.pdf", ByteArray(1_000) { 9 }))
        assertEquals(201, upload("@inbox/a.jpg", ByteArray(1_000) { 9 }))
        assertEquals("anywhere else still asks for it", 403, upload(File(home, "x.bin").absolutePath, ByteArray(10)))
    }

    @Test
    fun theRestOfATypeFolderStaysClosed() {
        pin.setRequiredEnabled(true)
        pin.setDevicePin("12345678")
        sharing.setReceiveTypeFolder(StorageCategory.Images, pictures.absolutePath)
        val body = ByteArray(10)
        assertTrue(upload(File(pictures, "run.sh").absolutePath, body) == 403)
        assertTrue(upload(File(pictures, "private/a.jpg").absolutePath, body) == 403)
        assertEquals(emptyList<File>(), pictures.listFiles().orEmpty().toList())
    }

    @Test
    fun aWholeFolderStaysTogether() {
        sharing.setReceiveTypeFolder(StorageCategory.Images, pictures.absolutePath)
        assertEquals(201, upload("@inbox/trip/a.jpg", ByteArray(1_000) { 9 }))
        assertTrue(File(chosen, "FileApex/trip/a.jpg").isFile)
        assertEquals(emptyList<File>(), pictures.listFiles().orEmpty().toList())
    }

    @Test
    fun aTypeFolderThatIsGoneFallsBackToTheReceiveFolder() {
        sharing.setReceiveTypeFolder(StorageCategory.Images, pictures.absolutePath)
        pictures.deleteRecursively()
        assertEquals(201, upload("@inbox/a.jpg", ByteArray(1_000) { 9 }))
        assertTrue(File(chosen, "FileApex/a.jpg").isFile)
    }
}
