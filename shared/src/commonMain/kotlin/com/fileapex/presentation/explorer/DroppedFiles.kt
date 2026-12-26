package com.fileapex.presentation.explorer

import com.fileapex.di.FileApexServices
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.presence.RouteUse
import com.fileapex.domain.transfer.LocalTransferTree
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferBatchResult
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.TransferDropUri
import com.fileapex.util.cancellableCatching

/** Files dropped on a folder: sent when the folder is on another device, downloaded when they come from one. */
internal class DroppedFiles(
    private val target: BrowseTarget,
    private val sendToDevices: suspend (List<MultiCopySource>, List<MultiCopyDeviceOption>) -> TransferBatchResult
) {
    /** [localPaths] are on this device like the folder itself, so the caller moves them. */
    class Outcome(val failure: Throwable?, val localPaths: List<String>)

    suspend fun bringIn(paths: List<String>, destination: String): Outcome = when (target) {
        is BrowseTarget.Local -> {
            val failures = paths.filter { localPathOfDrop(it) == null }.mapNotNull { payload ->
                cancellableCatching("DroppedFiles download") { downloadDrop(payload, destination) }.exceptionOrNull()
            }
            Outcome(failures.firstOrNull(), paths.mapNotNull { localPathOfDrop(it) })
        }
        is BrowseTarget.Remote -> Outcome(sendToTarget(target, paths.mapNotNull { localPathOfDrop(it) }, destination), emptyList())
        is BrowseTarget.Demo -> Outcome(null, emptyList())
    }

    private suspend fun sendToTarget(remote: BrowseTarget.Remote, localPaths: List<String>, destination: String): Throwable? {
        if (localPaths.isEmpty()) return null
        return cancellableCatching("DroppedFiles send") {
            val device = MultiCopyDeviceOption(
                deviceId = remote.deviceId,
                deviceName = remote.displayName,
                isLocal = false,
                host = remote.host,
                port = remote.port,
                destinationRoot = destination
            )
            val batch = sendToDevices(LocalTransferTree.expandAbsolutePaths(localPaths), listOf(device))
            check(!batch.allFailed && !batch.partialFailure) { batch.summaryMessage }
        }.exceptionOrNull()
    }

    private suspend fun downloadDrop(payload: String, destination: String) {
        val parsed = parseDropPayload(payload)
        val device = FileApexServices.deviceRepository.getDevice(checkNotNull(parsed.remoteDeviceId)) ?: error("device missing")
        val endpoint = FileApexServices.presenceMonitor.probeNow(device, RouteUse.Bulk)
        FileApexServices.transferService.downloadRemoteToDownloads(
            host = endpoint?.host ?: device.lastKnownIp,
            port = endpoint?.port ?: device.port,
            items = listOf(
                RemoteFileItem(
                    name = parsed.name,
                    absolutePath = parsed.path,
                    sizeBytes = parsed.size,
                    lastModified = parsed.modifiedEpochMs,
                    isDirectory = false,
                    mimeType = "application/octet-stream"
                )
            ),
            destinationDirectory = destination
        )
    }

    private data class DropPayload(
        val path: String,
        val name: String,
        val size: Long,
        val modifiedEpochMs: Long,
        val remoteDeviceId: String?
    )

    private fun parseDropPayload(payload: String): DropPayload {
        val parsed = TransferDropUri.parse(payload)
            ?: return DropPayload(payload, payload.substringAfterLast('/'), 0L, 0L, null)
        return DropPayload(parsed.path, parsed.name, parsed.size, parsed.modifiedEpochMs, parsed.sourceDeviceId.takeUnless { parsed.isLocal })
    }

    private fun localPathOfDrop(payload: String): String? {
        val parsed = parseDropPayload(payload)
        return if (parsed.remoteDeviceId == null) parsed.path else null
    }
}
