package com.fileapex.data.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.files.DirectoryListing
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.files.NameConflicts
import com.fileapex.data.files.LocalFileRepository
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.domain.model.ClipboardPayload
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.transfer.LocalTransferTree
import com.fileapex.domain.transfer.modifiedOnSource
import com.fileapex.domain.transfer.MultiCopyBroadcastEngine
import com.fileapex.domain.transfer.MultiCopyDestinations
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopyResult
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferBatchScheduler
import com.fileapex.domain.transfer.TransferJob
import com.fileapex.domain.transfer.TransferTransactionIds
import com.fileapex.i18n.AppI18n
import com.fileapex.network.FileApexClient
import com.fileapex.network.SocketFileStreamer
import com.fileapex.network.TransferRuntime
import com.fileapex.network.discardUpload
import com.fileapex.network.transferCatching
import com.fileapex.platform.prepareLocalDirectoryAccess
import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.trashLocalEntriesQuietly
import com.fileapex.platform.defaultDownloadsDir
import com.fileapex.network.listVolumes
import com.fileapex.platform.generateDeviceId
import com.fileapex.util.PathUtils
import com.fileapex.util.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import com.fileapex.io.File
import com.fileapex.io.lastModified
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * Stream I/O for copy/paste/download/browse listing.
 * Outbound Multi Copy and explorer transfer actions enter through [com.fileapex.domain.transfer.TransferManager].
 * Every multi-item operation runs through [TransferBatchScheduler].
 */
class FileTransferService(
    private val localFiles: LocalFileRepository = LocalFileRepository(),
    private val client: FileApexClient
) {
    private val multiCopyEngine = MultiCopyBroadcastEngine(client)

    suspend fun listLocal(path: String, bypassCache: Boolean = false, includeHidden: Boolean = false): DirectoryListing {
        prepareLocalDirectoryAccess(path)
        return withContext(Dispatchers.IO) {
            localFiles.listDirectory(path, bypassCache = bypassCache, includeHidden = includeHidden).getOrThrow()
        }
    }

    suspend fun listRemote(host: String, port: Int, path: String): List<RemoteFileItem> =
        withContext(Dispatchers.IO) {
            client.listFiles(host, port, path)
        }

    suspend fun listRemoteVolumes(host: String, port: Int): List<com.fileapex.platform.StorageVolume> =
        withContext(Dispatchers.IO) {
            client.listVolumes(host, port)
        }

    /** [cut] marks the set to move on paste ([TransferClipboard.cutAll]). */
    fun copyLocalFiles(
        localIdentity: LocalIdentity,
        items: List<RemoteFileItem>,
        hostForPeers: String,
        cut: Boolean = false
    ) {
        require(items.isNotEmpty()) { AppI18n.t("select_at_least_one_file_to_copy") }
        val payloads = items.map { item ->
            ClipboardPayload(
                sourceDeviceId = localIdentity.deviceId,
                sourceDeviceName = localIdentity.deviceName,
                sourceHost = hostForPeers,
                sourcePort = localIdentity.sharePort,
                remoteAbsolutePath = item.absolutePath,
                fileName = item.name,
                sizeBytes = item.sizeBytes,
                mimeType = item.mimeType,
                isLocalSource = true,
                isDirectory = item.isDirectory,
                modifiedEpochMs = item.lastModified
            )
        }
        if (cut) TransferClipboard.cutAll(payloads) else TransferClipboard.copyAll(payloads)
    }

    fun copyRemoteFiles(
        sourceDeviceId: String,
        sourceDeviceName: String,
        host: String,
        port: Int,
        items: List<RemoteFileItem>,
        cut: Boolean = false
    ) {
        require(items.isNotEmpty()) { AppI18n.t("select_at_least_one_file_to_copy") }
        val payloads = items.map { item ->
            ClipboardPayload(
                sourceDeviceId = sourceDeviceId,
                sourceDeviceName = sourceDeviceName,
                sourceHost = host,
                sourcePort = port,
                remoteAbsolutePath = item.absolutePath,
                fileName = item.name,
                sizeBytes = item.sizeBytes,
                mimeType = item.mimeType,
                isLocalSource = false,
                isDirectory = item.isDirectory,
                modifiedEpochMs = item.lastModified
            )
        }
        if (cut) TransferClipboard.cutAll(payloads) else TransferClipboard.copyAll(payloads)
    }

    /**
     * Broadcast selected file(s) to destinations. Engine-only, call via
     * [com.fileapex.domain.transfer.TransferManager.sendToDevices].
     */
    internal suspend fun multiCopyToDevices(
        sources: List<MultiCopySource>,
        selectedDevices: List<MultiCopyDeviceOption>,
        transferKey: String? = null
    ): List<MultiCopyResult> = withContext(TransferRuntime.outbound) {
        require(sources.isNotEmpty()) { AppI18n.t("select_at_least_one_file") }
        require(selectedDevices.isNotEmpty()) { AppI18n.t("select_destination_device") }
        TransferActivityGuard.addBatchBytes(
            sources.filterNot { it.isDirectory }.sumOf { it.sizeBytes } * selectedDevices.size
        )
        val jobs = MultiCopyDestinations.distinct(sources).map { source ->
            TransferJob(
                label = source.fileName,
                sizeBytes = source.sizeBytes,
                isDirectory = source.isDirectory,
                relativePath = source.relativeDestPath
            ) {
                multiCopyEngine.broadcast(listOf(source), MultiCopyDestinations.of(source, selectedDevices), transferKey).first()
            }
        }
        TransferBatchScheduler.runAll(jobs) { job, failure ->
            MultiCopyResult(
                fileName = job.label,
                succeededDeviceIds = emptySet(),
                failures = selectedDevices.associate { option ->
                    option.deviceId to (failure.message ?: AppI18n.t("transfer_failed_on", option.deviceName))
                }
            )
        }
    }

    /** Undoes what [multiCopyToDevices] left unfinished under [transferKey]; files that arrived whole stay. */
    internal suspend fun discardPartialCopies(
        sources: List<MultiCopySource>,
        selectedDevices: List<MultiCopyDeviceOption>,
        transferKey: String
    ) = withContext(TransferRuntime.outbound) {
        val files = MultiCopyDestinations.distinct(sources).filterNot { it.isDirectory }
        for (device in selectedDevices.filterNot { it.isLocal }) {
            for (file in files) {
                val target = MultiCopyDestinations.preferredPath(file, device)
                val transactionId = TransferTransactionIds.forQueueRow(transferKey, file.relativeDestPath, device.deviceId)
                // One that is gone or too old to know the call answers no better for the next file.
                if (!client.discardUpload(device.host, device.port, target, transactionId)) break
            }
        }
    }

    suspend fun listRemoteRecursively(
        host: String,
        port: Int,
        baseRemotePath: String,
        relativePrefix: String
    ): List<MultiCopySource.Remote> = withContext(Dispatchers.IO) {
        val out = mutableListOf<MultiCopySource.Remote>()
        val name = baseRemotePath.substringAfterLast('/').substringAfterLast('\\')
        val listed = transferCatching("FileTransferService: client.listFiles") { client.listFiles(host, port, baseRemotePath) }
        out += MultiCopySource.Remote(
            fileName = name,
            sizeBytes = 0L,
            absolutePath = baseRemotePath,
            host = host,
            port = port,
            isDirectory = true,
            relativeDestPath = relativePrefix,
            listingError = listed.exceptionOrNull()
        )
        for (child in listed.getOrDefault(emptyList())) {
            if (LocalTransferTree.isIgnoredTransferFile(child.name)) continue
            val relative = "$relativePrefix/${child.name}"
            if (child.isDirectory) {
                out += listRemoteRecursively(host, port, child.absolutePath, relative)
            } else {
                out += MultiCopySource.Remote(
                    fileName = child.name,
                    sizeBytes = child.sizeBytes,
                    absolutePath = child.absolutePath,
                    host = host,
                    port = port,
                    isDirectory = false,
                    relativeDestPath = relative,
                    modifiedEpochMs = child.lastModified
                )
            }
        }
        out
    }

    /** [choices] answers each clashing name ([NameConflicts]); a name with no answer keeps both. */
    suspend fun pasteIntoLocal(
        targetDirectory: String,
        choices: Map<String, NameConflictChoice> = emptyMap(),
        replaceTrash: (List<String>) -> Unit = ::trashLocalEntriesQuietly
    ): List<String> = withContext(TransferRuntime.outbound) {
        val payloads = TransferClipboard.peekAll()
        check(payloads.isNotEmpty()) { AppI18n.t("clipboard_empty") }
        val targetPaths = mutableListOf<String>()
        val replacing = mutableListOf<Pair<String, String>>()
        val jobs = mutableListOf<TransferJob<JobOutcome>>()
        for (payload in payloads) {
            val choice = choices[payload.fileName]
            val targetPath = NameConflicts.landingPath(targetDirectory, payload.fileName, choice, targetPaths.toSet()) ?: continue
            targetPaths += targetPath
            if (choice == NameConflictChoice.Replace) replacing += targetPath to PathUtils.join(targetDirectory, payload.fileName)
            if (!payload.isDirectory) {
                jobs += fileJob(payload.fileName, payload.sizeBytes, payload.fileName, isReceive = !payload.isLocalSource) { progress ->
                    copyIntoLocal(payload, payload.remoteAbsolutePath, targetPath, payload.sizeBytes, payload.modifiedEpochMs, progress)
                }
                continue
            }
            SystemFileSystem.createDirectories(Path(targetPath))
            for (entry in treeOf(payload)) {
                val dest = rebase(targetPath, payload.fileName, entry.relativeDestPath)
                jobs += if (entry.isDirectory) {
                    directoryJob(entry) { SystemFileSystem.createDirectories(Path(dest)) }
                } else {
                    fileJob(entry.fileName, entry.sizeBytes, entry.relativeDestPath, isReceive = !payload.isLocalSource) { progress ->
                        copyIntoLocal(payload, entry.absolutePath, dest, entry.sizeBytes, entry.modifiedOnSource, progress)
                    }
                }
            }
        }
        runOrThrow(jobs, "paste_failed")
        replacing.forEach { (landed, finalPath) -> NameConflicts.finishReplace(landed, finalPath, replaceTrash) }
        targetPaths.map { landed -> replacing.firstOrNull { it.first == landed }?.second ?: landed }
    }

    suspend fun pasteIntoRemote(
        host: String,
        port: Int,
        targetDirectory: String
    ): List<String> = withContext(TransferRuntime.outbound) {
        val payloads = TransferClipboard.peekAll()
        check(payloads.isNotEmpty()) { AppI18n.t("clipboard_empty") }
        val targetPaths = mutableListOf<String>()
        val jobs = mutableListOf<TransferJob<JobOutcome>>()
        for (payload in payloads) {
            val remoteTarget = PathUtils.join(targetDirectory, payload.fileName)
            targetPaths += remoteTarget
            if (!payload.isDirectory) {
                jobs += fileJob(payload.fileName, payload.sizeBytes, payload.fileName) { progress ->
                    copyIntoRemote(payload, payload.remoteAbsolutePath, payload.sizeBytes, payload.modifiedEpochMs, host, port, remoteTarget, progress)
                }
                continue
            }
            for (entry in treeOf(payload)) {
                val dest = PathUtils.join(targetDirectory, entry.relativeDestPath)
                jobs += if (entry.isDirectory) {
                    directoryJob(entry) { client.createDirectory(host, port, dest) }
                } else {
                    fileJob(entry.fileName, entry.sizeBytes, entry.relativeDestPath) { progress ->
                        copyIntoRemote(payload, entry.absolutePath, entry.sizeBytes, entry.modifiedOnSource, host, port, dest, progress)
                    }
                }
            }
        }
        runOrThrow(jobs, "paste_failed")
        targetPaths
    }

    /**
     * Streams remote file(s) onto this device under Downloads/FileApex.
     * [onProgress] reports bytes for a single file download.
     */
    suspend fun downloadRemoteToDownloads(
        host: String,
        port: Int,
        items: List<RemoteFileItem>,
        destinationDirectory: String? = null,
        onProgress: ((receivedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): List<String> = withContext(TransferRuntime.outbound) {
        require(items.isNotEmpty()) { AppI18n.t("select_at_least_one_file_to_download") }
        require(onProgress == null || items.singleOrNull()?.isDirectory == false)
        val explicitDest = destinationDirectory?.takeIf { it.isNotBlank() }
        val downloadsRoot = explicitDest ?: defaultDownloadsDir()
        SystemFileSystem.createDirectories(Path(downloadsRoot))
        val downloadedPaths = mutableListOf<String>()
        val jobs = mutableListOf<TransferJob<JobOutcome>>()
        for (item in items) {
            val itemRoot = if (explicitDest == null && !item.isDirectory) com.fileapex.platform.DownloadsPaths.landingFolder(item.name, downloadsRoot) else downloadsRoot
            val targetPath = UniqueFileNames.resolveInDirectory(itemRoot, item.name, downloadedPaths.toSet())
            downloadedPaths += targetPath
            if (!item.isDirectory) {
                jobs += fileJob(item.name, item.sizeBytes, item.name, isReceive = true) { progress ->
                    download(host, port, item.absolutePath, targetPath, item.sizeBytes, item.lastModified) { received, total ->
                        progress(received, total)
                        onProgress?.invoke(received, total)
                    }
                }
                continue
            }
            SystemFileSystem.createDirectories(Path(targetPath))
            for (entry in listRemoteRecursively(host, port, item.absolutePath, item.name)) {
                val dest = rebase(targetPath, item.name, entry.relativeDestPath)
                jobs += if (entry.isDirectory) {
                    directoryJob(entry) { SystemFileSystem.createDirectories(Path(dest)) }
                } else {
                    fileJob(entry.fileName, entry.sizeBytes, entry.relativeDestPath, isReceive = true) { progress ->
                        download(host, port, entry.absolutePath, dest, entry.sizeBytes, entry.modifiedEpochMs, progress)
                    }
                }
            }
        }
        val unregisterCancel = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.let { TransferActivityGuard.registerCancelable(it) }
        try { runOrThrow(jobs, "download_failed") } finally { unregisterCancel?.invoke() }
        downloadedPaths
    }

    private suspend fun treeOf(payload: ClipboardPayload): List<MultiCopySource> =
        if (payload.isLocalSource) {
            LocalTransferTree.expandAbsolutePaths(listOf(payload.remoteAbsolutePath))
        } else {
            listRemoteRecursively(payload.sourceHost, payload.sourcePort, payload.remoteAbsolutePath, payload.fileName)
        }

    private suspend fun copyIntoLocal(
        payload: ClipboardPayload,
        sourcePath: String,
        target: String,
        sizeBytes: Long,
        modifiedEpochMs: Long,
        onProgress: (Long, Long) -> Unit
    ) {
        if (payload.isLocalSource) {
            copyLocalToLocal(sourcePath, target, onProgress)
        } else {
            download(payload.sourceHost, payload.sourcePort, sourcePath, target, sizeBytes, modifiedEpochMs, onProgress)
        }
    }

    private suspend fun copyIntoRemote(
        payload: ClipboardPayload,
        sourcePath: String,
        sizeBytes: Long,
        modifiedEpochMs: Long,
        host: String,
        port: Int,
        remoteTarget: String,
        onProgress: (Long, Long) -> Unit
    ) {
        if (payload.isLocalSource) {
            client.uploads.uploadFromLocal(
                host = host,
                port = port,
                localSourcePath = sourcePath,
                remoteTargetPath = remoteTarget,
                transactionId = generateDeviceId(),
                transactionTimestampEpochMs = TimeUtils.now(),
                onProgress = onProgress
            )
        } else {
            client.relays.relayRemoteFile(
                sourceHost = payload.sourceHost,
                sourcePort = payload.sourcePort,
                sourcePath = sourcePath,
                sizeBytes = sizeBytes,
                host = host,
                port = port,
                remoteTargetPath = remoteTarget,
                transactionId = generateDeviceId(),
                transactionTimestampEpochMs = TimeUtils.now(),
                modifiedEpochMs = modifiedEpochMs,
                onProgress = onProgress
            )
        }
    }

    private suspend fun download(
        host: String,
        port: Int,
        remotePath: String,
        target: String,
        sizeBytes: Long,
        modifiedEpochMs: Long,
        onProgress: ((Long, Long) -> Unit)? = null
    ) {
        Path(target).parent?.let { SystemFileSystem.createDirectories(it) }
        client.downloads.downloadToLocal(
            host = host,
            port = port,
            remotePath = remotePath,
            localTargetPath = target,
            expectedSizeBytes = sizeBytes.takeIf { it > 0L },
            modifiedEpochMs = modifiedEpochMs,
            onProgress = onProgress
        )
    }

    private fun rebase(targetRoot: String, rootName: String, relativeDestPath: String): String {
        val inner = relativeDestPath.removePrefix(rootName).trimStart('/')
        return if (inner.isEmpty()) targetRoot else PathUtils.join(targetRoot, inner)
    }

    private fun fileJob(
        label: String,
        sizeBytes: Long,
        relativePath: String,
        isReceive: Boolean = false,
        action: suspend (progress: (Long, Long) -> Unit) -> Unit
    ) = TransferJob(label, sizeBytes, isDirectory = false, relativePath = relativePath) {
        val streamKey = "file|${generateDeviceId()}"
        TransferActivityGuard.beginTransfer(fileName = label, streamKey = streamKey, isReceive = isReceive)
        try {
            action { done, total ->
                TransferActivityGuard.updateProgress(done, if (total > 0L) total else sizeBytes, streamKey = streamKey)
            }
        } finally {
            TransferActivityGuard.endTransfer(streamKey = streamKey)
        }
        JobOutcome(label)
    }

    private fun directoryJob(entry: MultiCopySource, action: suspend () -> Unit) =
        TransferJob(entry.fileName, 0L, isDirectory = true, relativePath = entry.relativeDestPath) {
            action()
            entry.listingError?.let { throw it }
            JobOutcome(entry.fileName)
        }

    private suspend fun runOrThrow(jobs: List<TransferJob<JobOutcome>>, failureKey: String) {
        val outcomes = TransferBatchScheduler.runAll(jobs) { job, failure -> JobOutcome(job.label, failure) }
        val failed = outcomes.filter { it.failure != null }
        if (failed.isEmpty()) return
        val first = failed.first()
        val firstError = checkNotNull(first.failure)
        if (outcomes.size == 1) throw firstError
        error(
            "${AppI18n.t(failureKey)} (${failed.size}/${outcomes.size}): ${first.label}: " +
                (firstError.message ?: firstError::class.simpleName.orEmpty())
        )
    }

    private fun copyLocalToLocal(source: String, target: String, onProgress: (Long, Long) -> Unit) {
        Path(target).parent?.let { SystemFileSystem.createDirectories(it) }
        val partPath = SocketFileStreamer.partPathFor(target)
        val sourceSize = SocketFileStreamer.fileLength(source)
        val offset = SocketFileStreamer.fileLength(partPath).coerceIn(0L, sourceSize)
        var copied = offset
        SocketFileStreamer.openAppender(partPath, offset).use { raf ->
            SocketFileStreamer.streamFromOffset(source, offset) { buffer, length ->
                raf.write(buffer, 0, length)
                copied += length
                onProgress(copied, sourceSize)
            }
        }
        SocketFileStreamer.finalizePart(partPath, target, modifiedEpochMs = File(source).lastModified())
    }

    private class JobOutcome(val label: String, val failure: Throwable? = null)
}
