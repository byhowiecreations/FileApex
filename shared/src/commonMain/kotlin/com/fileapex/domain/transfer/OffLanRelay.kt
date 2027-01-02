package com.fileapex.domain.transfer

import com.fileapex.cloud.drive.DriveRelayCoordinator
import com.fileapex.cloud.drive.DriveRelayPolicy
import com.fileapex.cloud.drive.DriveRelaySender
import com.fileapex.cloud.drive.driveLogError
import com.fileapex.cloud.drive.startDriveGrantIfNeeded
import com.fileapex.platform.DriveRelayNotifier
import com.fileapex.data.device.DeviceRepository
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CancellationException

internal data class OffLanRelayOutcome(
    val relayedNames: List<String>,
    val relayedIds: List<String> = emptyList(),
    val queueIds: List<String>,
    val desktopPendingNames: List<String>,
    val queueReason: String? = null,
    val explanation: String? = null
)

/** Hands a queued send to Google Drive for devices with no direct route, or says why it stays in the queue. */
internal class OffLanRelay(
    private val deviceRepository: DeviceRepository,
    private val deviceNames: suspend (List<String>) -> List<String>
) {
    suspend fun relayOrQueue(
        sources: List<MultiCopySource>,
        deviceIds: List<String>
    ): OffLanRelayOutcome {
        if (deviceIds.isEmpty()) {
            return OffLanRelayOutcome(emptyList(), emptyList(), emptyList(), emptyList())
        }
        fun queuedFor(reason: String, explanation: String? = null) = OffLanRelayOutcome(
            relayedNames = emptyList(),
            queueIds = deviceIds,
            desktopPendingNames = emptyList(),
            queueReason = reason,
            explanation = explanation
        )
        if (!DriveRelayPolicy.ensureReadyForSend()) {
            startDriveGrantIfNeeded()
            return queuedFor("drive_not_ready")
        }
        if (DriveRelayPolicy.needsSendPrompt()) {
            DriveRelayCoordinator.requestSendConfirmation(sources, deviceIds)
            return OffLanRelayOutcome(emptyList(), emptyList(), emptyList(), emptyList())
        }
        if (!DriveRelayPolicy.canSend()) {
            startDriveGrantIfNeeded()
            return queuedFor("drive_not_ready")
        }
        val refusal = DriveRelaySender.relayRefusal(sources, deviceIds)
        if (refusal != null) {
            return queuedFor("relay_refused", refusal)
        }
        // Drive takes files of this device only. Relaying just those would count the rest as delivered.
        val localSources = sources.filter { it is MultiCopySource.Local && it.absolutePath.isNotBlank() }
        if (localSources.size < sources.size || sources.any { it.listingError != null }) {
            return OffLanRelayOutcome(emptyList(), emptyList(), deviceIds, emptyList())
        }
        return cancellableCatching {
            val entries = DriveRelaySender.uploadDirectTransfers(localSources, deviceIds)
            val names = deviceNames(deviceIds)
            DriveRelayNotifier.notifyPosted(
                fileNames = entries.map { it.fileName }.distinct(),
                targetNames = names
            )
            OffLanRelayOutcome(
                relayedNames = names,
                relayedIds = deviceIds,
                queueIds = emptyList(),
                desktopPendingNames = desktopNamesAmong(deviceIds)
            )
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            driveLogError("Drive relay failed - queuing", error)
            DriveRelayNotifier.notifyFailed(
                fileName = localSources.firstOrNull()?.fileName.orEmpty(),
                queued = true
            )
            OffLanRelayOutcome(emptyList(), emptyList(), deviceIds, emptyList())
        }
    }

    private suspend fun desktopNamesAmong(deviceIds: List<String>): List<String> =
        deviceIds.mapNotNull { id ->
            val peer = deviceRepository.getDevice(id) ?: return@mapNotNull null
            if (PeerPlatform.isDesktop(peer.os, peer.platform)) peer.deviceName else null
        }
}
