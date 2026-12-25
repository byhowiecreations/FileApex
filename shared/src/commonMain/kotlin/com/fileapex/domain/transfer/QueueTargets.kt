package com.fileapex.domain.transfer

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.device.DeviceRepository
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.domain.presence.RouteUse
import com.fileapex.util.cancellableCatching

/** Which devices of a queued row can be sent to now, and how. */
internal class QueueTargets(
    private val deviceRepository: DeviceRepository,
    private val transferManager: TransferManager,
    private val presenceMonitor: PeerPresenceMonitor
) {
    suspend fun resolve(
        pendingIds: List<String>,
        userStarted: Boolean
    ): List<Pair<String, MultiCopyDeviceOption>> = buildList {
        for (deviceId in pendingIds) {
            val peer = deviceRepository.getDevice(deviceId) ?: continue
            val endpoint = resolveTransferEndpoint(peer, userStarted) ?: continue
            if (mustAnswer(deviceId) && !presenceMonitor.answersAt(peer, endpoint.first, endpoint.second)) continue
            deviceRepository.touchPeerLastSeen(deviceId, endpoint.first, endpoint.second)
            val option = cancellableCatching("resolving the remote device options for a queued item") {
                transferManager.resolveRemoteDeviceOptionsAtEndpoint(
                    deviceIds = listOf(deviceId),
                    host = endpoint.first,
                    port = endpoint.second
                ).firstOrNull()
            }.getOrNull() ?: continue
            add(deviceId to option)
        }
    }

    suspend fun isOnline(deviceId: String): Boolean =
        deviceRepository.getDevice(deviceId)?.let { presenceMonitor.isDeviceOnline(it) } == true

    suspend fun mustAnswer(deviceId: String): Boolean =
        deviceRepository.getDevice(deviceId)?.let { PeerPlatform.mustAnswerBeforeSending(it.os, it.platform) } == true

    suspend fun receivesThroughDrive(deviceId: String): Boolean =
        deviceRepository.getDevice(deviceId)?.let { PeerPlatform.receivesThroughDrive(it.os, it.platform) } != false

    private suspend fun resolveTransferEndpoint(peer: PairedDeviceEntity, userStarted: Boolean): Pair<String, Int>? =
        (if (userStarted) presenceMonitor.probeNow(peer, RouteUse.Bulk) else presenceMonitor.endpointIfOnline(peer, RouteUse.Bulk))
            ?.let { it.host to it.port }
}
