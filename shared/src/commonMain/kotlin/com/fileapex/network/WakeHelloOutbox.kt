package com.fileapex.network

import kotlin.concurrent.Volatile
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching

/** What goes out on UDP 8888: one signed hello per paired peer. There is no unsigned wake any more. */
object WakeHelloOutbox {
    @Volatile
    private var recipients: List<WakeRecipient> = emptyList()

    fun setRoster(devices: List<PairedDeviceEntity>) {
        recipients = devices
            .filter { !it.isRemoved && it.publicKey.isNotBlank() }
            .map { WakeRecipient(it.deviceId, it.publicKey) }
    }

    fun recipientCount(): Int = recipients.size

    fun payloads(): List<ByteArray> = cancellableCatching("WakeHelloOutbox: loadLocalIdentity") {
        val identity = loadLocalIdentity()
        WakeHello.build(
            identity.deviceId,
            identity.sharePort,
            recipients,
            TimeUtils.now(),
            secureRandomBytes(8),
            ClipboardPairAuthenticator
        )
    }.getOrDefault(emptyList())

    /** One signed packet to a single peer, used to acknowledge a hello. */
    fun sendAck(to: PairedDeviceEntity, host: String) {
        val identity = loadLocalIdentity()
        val packets = WakeHello.build(
            identity.deviceId,
            identity.sharePort,
            listOf(WakeRecipient(to.deviceId, to.publicKey)),
            TimeUtils.now(),
            secureRandomBytes(8),
            ClipboardPairAuthenticator,
            ack = true
        )
        if (packets.isEmpty()) return
        sendUdp(host, WakeProtocol.PORT, packets)
    }
}
