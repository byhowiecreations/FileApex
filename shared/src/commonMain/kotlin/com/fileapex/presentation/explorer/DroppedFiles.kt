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
                cancellableCatching("DroppedFiles download") { downloadDroppedFile(payload, destination) }.exceptionOrNull()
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

    private fun localPathOfDrop(payload: String): String? {
        val parsed = TransferDropUri.parse(payload) ?: return payload
        return parsed.path.takeIf { parsed.isLocal }
    }
}

/** Fetches the file or folder a drag from another device's pane stands for into [destination] and returns its path here. */
internal suspend fun downloadDroppedFile(payload: String, destination: String): String {
    val parsed = TransferDropUri.parse(payload)?.takeUnless { it.isLocal } ?: error("not a file of another device")
    val device = FileApexServices.deviceRepository.getDevice(parsed.sourceDeviceId) ?: error("device missing")
    val endpoint = FileApexServices.presenceMonitor.probeNow(device, RouteUse.Bulk)
    return FileApexServices.transferService.downloadRemoteToDownloads(
        host = endpoint?.host ?: device.lastKnownIp,
        port = endpoint?.port ?: device.port,
        items = listOf(
            RemoteFileItem(
                name = parsed.name,
                absolutePath = parsed.path,
                sizeBytes = parsed.size,
                lastModified = parsed.modifiedEpochMs,
                isDirectory = parsed.isDirectory,
                mimeType = "application/octet-stream"
            )
        ),
        destinationDirectory = destination
    ).single()
}
