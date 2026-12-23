package com.fileapex.security.tls

import com.fileapex.cloud.seal.ClusterKeyHandover
import com.fileapex.cloud.seal.ClusterRecordKeys
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.network.FileApexClient
import com.fileapex.util.TimeUtils

/** One round trip of the pin announcement: this device's pin and cluster key go out, the peer's answer is applied. */
internal class TlsPinExchange(
    private val repository: DeviceRepository,
    private val client: FileApexClient,
    private val now: () -> Long = TimeUtils::now
) {
    /** [outcome] is null when the peer sent nothing back; [theirKeyId] is empty when it named no key this device may take. */
    class Answer(val outcome: TlsAnnouncementOutcome?, val theirKeyId: String = "")

    /** Null when there is nothing to send: no TLS identity here yet, or no key of [device] to seal with. */
    suspend fun with(device: PairedDeviceEntity): Answer? {
        val localId = loadLocalIdentity().deviceId
        val announcement = TlsPinAnnouncements.build(localId, device, now(), ClusterKeyHandover.forRecipient(device.deviceId)) ?: return null
        val reply = client.announceTlsPin(device.lastKnownIp, device.port, announcement) ?: return Answer(null)
        var theirKeyId = ""
        val outcome = TlsPinAnnouncements.accept(repository, reply, localId, now(), takeClusterKey = { key ->
            theirKeyId = key.id
            ClusterRecordKeys.adopt(key)
        })
        return Answer(outcome, theirKeyId)
    }
}
