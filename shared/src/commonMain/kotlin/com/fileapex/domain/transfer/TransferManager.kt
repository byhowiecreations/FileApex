package com.fileapex.domain.transfer

import com.fileapex.data.files.NameConflictChoice
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.presence.RouteUse
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.network.FileApexClient
import com.fileapex.network.InboxTarget
import com.fileapex.platform.defaultDownloadsDir
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import com.fileapex.domain.transfer.verifiedFromDisk
import com.fileapex.network.TransferCancelledException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.fileapex.network.sendWakeBroadcast
import com.fileapex.util.cancellableCatching


/**
 * Outbound Multi Copy and explorer transfer actions.
 *
 * UI (explorer), Share Extension job handoff, and copy/paste/download must call here,
 * not [FileTransferService.multiCopyToDevices] or [MultiCopyBroadcastEngine] directly.
 * Stream fan-out stays in [FileTransferService] / [MultiCopyBroadcastEngine]; this class owns
 * readiness, device-option resolution, and public transfer entry points.
 */
class TransferManager(
    private val deviceRepository: () -> DeviceRepository,
    private val client: FileApexClient,
    private val transferService: FileTransferService,
    private val readinessCheck: () -> Boolean,
    private val identityProvider: () -> LocalIdentity,
    private val onlineDeviceIds: () -> Set<String>,
    private val presenceMonitor: () -> PeerPresenceMonitor
) {
    /**
     * Block until [FileApexServices] has finished init (DB + repositories).
     * External launch paths (Share Extension URI) must call this before enqueuing work.
     */
    suspend fun awaitReady(timeoutMs: Long = DEFAULT_READY_TIMEOUT_MS) {
        if (isReady()) return
        val deadline = TimeUtils.now() + timeoutMs
        while (!isReady()) {
            check(TimeUtils.now() < deadline) {
                "TransferManager is not ready, FileApexServices.init was not completed"
            }
            delay(READY_POLL_MS)
        }
    }

    fun isReady(): Boolean = readinessCheck()

    /**
     * In-app Multi Copy picker: This device + currently online paired peers
     * (excluding the device being browsed as the source).
     */
    suspend fun buildInAppDeviceOptions(sourceDeviceId: String): List<MultiCopyDeviceOption> {
        awaitReady()
        val identity = identityProvider()
        val onlineIds = onlineDeviceIds()
        val localHost = NetworkUtils.preferredLanIpv4()
        val options = mutableListOf(
            MultiCopyDeviceOption(
                deviceId = LocalIdentity.LOCAL_DEVICE_ID,
                deviceName = AppI18n.t("this_device_named", identity.deviceName),
                isLocal = true,
                host = localHost,
                port = identity.sharePort,
                destinationRoot = defaultDownloadsDir()
            )
        )
        val peers = deviceRepository().listDevices()
            .filter { it.deviceId != sourceDeviceId }
            .sortedBy { it.deviceName.lowercase() }
        val peerOptions = peers.map { peer ->
            resolveRemoteOptionFromRoster(
                deviceId = peer.deviceId,
                deviceName = peer.deviceName,
                host = peer.lastKnownIp,
                port = peer.port,
                appVersion = peer.clientVersion.takeIf { it.isNotEmpty() }
            )
        }
        options.addAll(peerOptions)
        return options
    }


    /**
     * Android system Share sheet picker: online paired peers only (no "This device").
     */
    suspend fun buildShareSheetDeviceOptions(): List<MultiCopyDeviceOption> {
        awaitReady()
        val identity = identityProvider()
        return buildInAppDeviceOptions(sourceDeviceId = identity.deviceId)
            .filter { !it.isLocal }
    }

    /**
     * Direct Share / one-tap send: use roster endpoint only, no pre-send network probe.
     * Upload starts immediately; [prepareForTransfer] handles stale endpoints only when needed.
     */
    suspend fun resolveRemoteDeviceOptionsForImmediateSend(
        deviceIds: List<String>
    ): List<MultiCopyDeviceOption> {
        awaitReady()
        require(deviceIds.isNotEmpty()) { AppI18n.t("select_destination_device") }
        val wanted = deviceIds.toSet()
        val peers = deviceRepository().listDevices().filter { it.deviceId in wanted }
        check(peers.isNotEmpty()) { AppI18n.t("selected_devices_not_paired") }
        return peers.map { peer ->
            resolveRemoteOptionFromRoster(
                deviceId = peer.deviceId,
                deviceName = peer.deviceName,
                host = peer.lastKnownIp,
                port = peer.port,
                appVersion = peer.clientVersion.takeIf { it.isNotEmpty() }
            )
        }
    }

    /**
     * Extension / handoff path: resolve explicit paired device IDs into transfer options
     * (no online filter, caller already chose destinations).
     */
    suspend fun resolveRemoteDeviceOptions(deviceIds: List<String>): List<MultiCopyDeviceOption> {
        awaitReady()
        require(deviceIds.isNotEmpty()) { AppI18n.t("select_destination_device") }
        val wanted = deviceIds.toSet()
        val peers = deviceRepository().listDevices().filter { it.deviceId in wanted }
        check(peers.isNotEmpty()) { AppI18n.t("selected_devices_not_paired") }
        return peers.map { peer ->
            resolveRemoteOptionFromRoster(
                deviceId = peer.deviceId,
                deviceName = peer.deviceName,
                host = peer.lastKnownIp,
                port = peer.port,
                appVersion = peer.clientVersion.takeIf { it.isNotEmpty() }
            )
        }
    }

    /**
     * Queue drain / post-probe sends: use the LAN endpoint that just passed reachability,
     * not a stale roster IP (common when a new phone joins the cluster).
     */
    suspend fun resolveRemoteDeviceOptionsAtEndpoint(
        deviceIds: List<String>,
        host: String,
        port: Int
    ): List<MultiCopyDeviceOption> {
        awaitReady()
        require(deviceIds.isNotEmpty()) { AppI18n.t("select_destination_device") }
        val wanted = deviceIds.toSet()
        val peers = deviceRepository().listDevices().filter { it.deviceId in wanted }
        check(peers.isNotEmpty()) { AppI18n.t("selected_devices_not_paired") }
        return peers.map { peer ->
            resolveRemoteOptionFromRoster(
                deviceId = peer.deviceId,
                deviceName = peer.deviceName,
                host = host,
                port = port,
                appVersion = peer.clientVersion.takeIf { it.isNotEmpty() }
            )
        }
    }

    /**
     * Canonical outbound send: sources + fully resolved device options → stream broadcast.
     */
    suspend fun sendToDevices(
        sources: List<MultiCopySource>,
        selectedDevices: List<MultiCopyDeviceOption>,
        skipTransferPrepare: Boolean = false,
        transferKey: String? = null
    ): TransferBatchResult {
        awaitReady()
        require(sources.isNotEmpty()) { AppI18n.t("select_at_least_one_file") }
        val firstFile = sources.firstOrNull()?.fileName.orEmpty()
        val destNames = selectedDevices.joinToString(", ") { it.deviceName }
        TransferActivityGuard.beginTransfer(fileName = firstFile, destinationDeviceName = destNames)
        try {
            return coroutineScope {
                // A child job, so a user cancel stops this batch without cancelling the caller (queue drain).
                val work = async { sendPrepared(sources, selectedDevices, skipTransferPrepare, transferKey) }
                val unregisterCancel = TransferActivityGuard.registerCancelable(
                    work,
                    currentCoroutineContext()[TransferOwner]?.id.orEmpty()
                )
                try {
                    work.await()
                } catch (cancelled: CancellationException) {
                    if (work.isCancelled && currentCoroutineContext().isActive) {
                        throw TransferCancelledException()
                    }
                    throw cancelled
                } finally {
                    unregisterCancel()
                }
            }
        } finally {
            TransferActivityGuard.endTransfer()
            cancellableCatching("TransferManager: FileApexServices.transferQueue.scheduleDrain") { FileApexServices.transferQueue.scheduleDrain() }
        }
    }

    /** Folders that could not be listed are listed again; whatever is still unreadable keeps its error and fails the send. */
    internal suspend fun relistFolders(sources: List<MultiCopySource>): List<MultiCopySource> = sources.flatMap { source ->
        when {
            source.listingError == null -> listOf(source)
            source is MultiCopySource.Remote ->
                transferService.listRemoteRecursively(source.host, source.port, source.absolutePath, source.relativeDestPath)
            else -> LocalTransferTree.relist(source as MultiCopySource.Local)
        }
    }

    internal suspend fun discardPartialSend(sources: List<MultiCopySource>, devices: List<MultiCopyDeviceOption>, transferKey: String) =
        transferService.discardPartialCopies(sources, devices, transferKey)

    private suspend fun sendPrepared(
        sources: List<MultiCopySource>,
        selectedDevices: List<MultiCopyDeviceOption>,
        skipTransferPrepare: Boolean,
        transferKey: String?
    ): TransferBatchResult {
        val verifiedSources = sources.verifiedFromDisk()
        val remoteTargets = selectedDevices.filter { !it.isLocal }
        if (remoteTargets.isNotEmpty()) {
            CoroutineScope(Dispatchers.IO).launch {
                cancellableCatching("TransferManager: sendWakeBroadcast") { sendWakeBroadcast() }
            }
        }
        val devicesForTransfer = if (remoteTargets.isEmpty()) {
            selectedDevices
        } else {
            val directDevices = refreshRemoteHosts(selectedDevices)
            val needsResolution = directDevices.filter { !it.isLocal && (it.host.isBlank() || !NetworkUtils.isUsableLanIpv4(it.host)) }
            if (needsResolution.isNotEmpty() && !skipTransferPrepare) {
                presenceMonitor().prepareForTransfer(needsResolution)
                refreshRemoteHosts(selectedDevices)
            } else {
                directDevices
            }
        }
        val firstPass = transferService.multiCopyToDevices(verifiedSources, devicesForTransfer, transferKey)
        val results = if (skipTransferPrepare) {
            firstPass
        } else {
            retryMovedPeers(verifiedSources, firstPass, devicesForTransfer, transferKey)
        }
        return TransferBatchResult.from(results, verifiedSources, devicesForTransfer)
    }

    fun copyLocalFiles(
        localIdentity: LocalIdentity,
        items: List<RemoteFileItem>,
        hostForPeers: String,
        cut: Boolean = false
    ) {
        transferService.copyLocalFiles(localIdentity, items, hostForPeers, cut)
    }

    fun copyRemoteFiles(
        sourceDeviceId: String,
        sourceDeviceName: String,
        host: String,
        port: Int,
        items: List<RemoteFileItem>,
        cut: Boolean = false
    ) {
        transferService.copyRemoteFiles(sourceDeviceId, sourceDeviceName, host, port, items, cut)
    }

    suspend fun pasteIntoLocal(targetDirectory: String, choices: Map<String, NameConflictChoice>): List<String> =
        transferService.pasteIntoLocal(targetDirectory, choices)

    suspend fun pasteIntoRemote(host: String, port: Int, targetDirectory: String): List<String> =
        transferService.pasteIntoRemote(host, port, targetDirectory)

    suspend fun downloadRemoteToDownloads(
        host: String,
        port: Int,
        items: List<RemoteFileItem>,
        onProgress: ((Long, Long) -> Unit)? = null
    ): List<String> = transferService.downloadRemoteToDownloads(host, port, items, onProgress = onProgress)

    /**
     * Share Extension / desktop drop consumer: local absolute files **or folders** + paired device IDs.
     * Folders are expanded via [LocalTransferTree] so nested structure is preserved on the peer.
     */
    suspend fun sendLocalPathsToDeviceIds(
        absolutePaths: List<String>,
        deviceIds: List<String>
    ): TransferBatchResult {
        awaitReady()
        require(absolutePaths.isNotEmpty()) { AppI18n.t("nothing_to_send") }
        val sources = LocalTransferTree.expandAbsolutePaths(absolutePaths)
        check(sources.isNotEmpty()) {
            AppI18n.t("nothing_to_send_empty_folder")
        }
        val options = resolveRemoteDeviceOptions(deviceIds)
        return sendToDevices(sources, options)
    }

    /**
     * Sends go straight to the stored endpoint. Only peers that refused the connection are
     * re-resolved, and only if they turn out to have moved are their failed sources resent, once.
     */
    private suspend fun retryMovedPeers(
        sources: List<MultiCopySource>,
        results: List<MultiCopyResult>,
        devices: List<MultiCopyDeviceOption>,
        transferKey: String?
    ): List<MultiCopyResult> {
        val unreachableIds = results.flatMapTo(HashSet()) { it.unreachableDeviceIds }
        if (unreachableIds.isEmpty() || results.size != sources.size) return results
        val stale = devices.filter { it.deviceId in unreachableIds }
        for (target in stale) {
            deviceRepository().getDevice(target.deviceId)?.let { presenceMonitor().reportRouteFailure(it, target.host) }
        }
        presenceMonitor().primePeersForTransfer(stale)
        val staleById = stale.associateBy { it.deviceId }
        val moved = refreshRemoteHosts(stale).filter { refreshed ->
            val before = staleById.getValue(refreshed.deviceId)
            refreshed.host.isNotBlank() && (refreshed.host != before.host || refreshed.port != before.port)
        }
        if (moved.isEmpty()) return results
        val merged = results.toMutableList()
        coroutineScope {
            moved.map { device ->
                async {
                    val indexes = results.indices.filter { device.deviceId in results[it].unreachableDeviceIds }
                    val retried = transferService.multiCopyToDevices(indexes.map { sources[it] }, listOf(device), transferKey)
                    indexes.zip(retried)
                }
            }.awaitAll()
        }.forEach { pairs ->
            for ((index, retry) in pairs) {
                merged[index] = merged[index].mergedWith(retry)
            }
        }
        return merged
    }

    private suspend fun refreshRemoteHosts(
        options: List<MultiCopyDeviceOption>
    ): List<MultiCopyDeviceOption> = options.map { option ->
        if (option.isLocal) return@map option
        val peer = deviceRepository().getDevice(option.deviceId) ?: return@map option
        presenceMonitor().probeNow(peer, RouteUse.Bulk)?.let { direct ->
            return@map option.copy(host = direct.host, port = direct.port)
        }
        val host = peer.lastKnownIp.trim()
        if (!NetworkUtils.isUsableLanIpv4(host)) return@map option
        if (host == option.host.trim() && peer.port == option.port) return@map option
        option.copy(host = host, port = peer.port)
    }

    private fun resolveRemoteOptionFromRoster(
        deviceId: String,
        deviceName: String,
        host: String,
        port: Int,
        appVersion: String?
    ): MultiCopyDeviceOption {
        return MultiCopyDeviceOption(
            deviceId = deviceId,
            deviceName = deviceName,
            isLocal = false,
            host = host,
            port = port,
            // The receiver decides where its own receive folder is.
            destinationRoot = InboxTarget.ROOT,
            appVersion = appVersion
        )
    }

    companion object {
        private const val DEFAULT_READY_TIMEOUT_MS = 60_000L
        private const val READY_POLL_MS = 50L
    }
}

/**
 * Normalized outcome of a multi-device send, shared by explorer UI and extension handoff.
 */
data class TransferBatchResult(
    val results: List<MultiCopyResult>,
    val summaryMessage: String,
    val allFailed: Boolean,
    val partialFailure: Boolean
) {
    /** Devices whose user cancelled the receive. The queue pauses these instead of retrying them. */
    val cancelledByReceiverDeviceIds: Set<String> get() = results.flatMapTo(HashSet()) { it.cancelledByReceiverDeviceIds }

    companion object {
        fun from(
            results: List<MultiCopyResult>,
            sources: List<MultiCopySource>,
            selectedDevices: List<MultiCopyDeviceOption>
        ): TransferBatchResult {
            val cancelledIds = results.flatMapTo(HashSet()) { it.cancelledByReceiverDeviceIds }
            val failCount = results.sumOf { result -> result.failures.keys.count { it !in result.cancelledByReceiverDeviceIds } }
            val okDevices = results.flatMap { it.succeededDeviceIds }.toSet()
            val allFailed = okDevices.isEmpty() && failCount > 0
            val message = when {
                failCount == 0 && cancelledIds.isNotEmpty() -> AppI18n.t("send_cancelled_by_receiver")
                failCount == 0 -> {
                    val deviceLabel = if (selectedDevices.size == 1) {
                        selectedDevices.first().deviceName
                    } else {
                        AppI18n.plural("n_devices", selectedDevices.size, selectedDevices.size.toString())
                    }
                    if (sources.size == 1) {
                        AppI18n.t("sent_named_to", sources.first().fileName, deviceLabel)
                    } else {
                        AppI18n.t("sent_n_files_to", sources.size.toString(), deviceLabel)
                    }
                }
                allFailed -> AppI18n.t("send_failed_all_destinations")
                else -> AppI18n.plural("send_finished_errors", failCount, failCount.toString())
            }
            return TransferBatchResult(
                results = results,
                summaryMessage = message,
                allFailed = allFailed,
                partialFailure = failCount > 0 && !allFailed
            )
        }
    }
}
