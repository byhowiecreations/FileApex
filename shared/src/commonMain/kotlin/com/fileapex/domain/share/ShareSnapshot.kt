package com.fileapex.domain.share

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.util.cancellableCatching
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One paired device the share sheet can send to: where it was last seen and the TLS keys it is pinned to. */
@Serializable
data class SharePeer(
    val id: String,
    val name: String,
    val platform: String,
    val host: String,
    val httpPort: Int,
    val tlsPort: Int,
    val pin: String,
    val pinAlt: String
) {
    /** The device row the route table is built from, so the sheet dials exactly like the app. */
    fun asDevice() = PairedDeviceEntity(
        deviceId = id, deviceName = name, lastKnownIp = host, port = httpPort, publicKeyHash = "", rootPath = "",
        platform = platform, tlsPin = pin, tlsPinAlt = pinAlt, tlsPort = tlsPort
    )
}

/** What the app knows that the share sheet process cannot read itself: this device's id and the reachable paired devices. */
@Serializable
data class ShareSnapshot(val localDeviceId: String, val peers: List<SharePeer>)

/** The app writes the snapshot into the shared app group folder; the share sheet only reads it. */
object ShareSnapshots {
    private const val FILE = "share-snapshot.json"
    private val json = Json { ignoreUnknownKeys = true }

    fun of(localDeviceId: String, devices: List<PairedDeviceEntity>) = ShareSnapshot(
        localDeviceId = localDeviceId,
        peers = devices.filter { !it.isRemoved && it.lastKnownIp.isNotBlank() && it.port > 0 }.map {
            SharePeer(it.deviceId, it.deviceName, it.platform, it.lastKnownIp.trim(), it.port, it.tlsPort, it.tlsPin, it.tlsPinAlt)
        }
    )

    fun encode(snapshot: ShareSnapshot): String = json.encodeToString(ShareSnapshot.serializer(), snapshot)

    fun decode(text: String): ShareSnapshot? =
        cancellableCatching("ShareSnapshots: reading the snapshot") { json.decodeFromString(ShareSnapshot.serializer(), text) }.getOrNull()

    /** Replaces the file in one step so the sheet never reads a half-written snapshot. */
    fun write(folderPath: String, snapshot: ShareSnapshot) {
        val folder = Path(folderPath)
        SystemFileSystem.createDirectories(folder)
        val temp = Path(folder, "$FILE.tmp")
        SystemFileSystem.sink(temp).buffered().use { it.writeString(encode(snapshot)) }
        SystemFileSystem.atomicMove(temp, Path(folder, FILE))
    }

    fun read(folderPath: String): ShareSnapshot? {
        val file = Path(folderPath, FILE)
        if (!SystemFileSystem.exists(file)) return null
        return cancellableCatching("ShareSnapshots: opening the snapshot file") {
            SystemFileSystem.source(file).buffered().use { it.readString() }
        }.getOrNull()?.let(::decode)
    }
}
