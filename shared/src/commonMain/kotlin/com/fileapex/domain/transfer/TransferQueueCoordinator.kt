package com.fileapex.domain.transfer

import com.fileapex.concurrent.concurrentSet
import com.fileapex.cloud.drive.DriveRelayCoordinator
import com.fileapex.cloud.drive.DriveRelayPolicy
import com.fileapex.cloud.drive.DriveRelaySender
import com.fileapex.cloud.drive.driveLog
import com.fileapex.cloud.drive.driveLogError
import com.fileapex.cloud.drive.startDriveGrantIfNeeded
import com.fileapex.di.FileApexServices
import com.fileapex.platform.DriveRelayNotifier
import com.fileapex.data.db.PendingTransferDao
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import com.fileapex.data.db.QueuedTransferSourceKind
import com.fileapex.i18n.AppI18n
import com.fileapex.data.device.DeviceRepository
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.network.TransferCancelledException
import com.fileapex.push.FileWaitingPush
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import com.fileapex.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.fileapex.platform.generateDeviceId
import com.fileapex.domain.share.StagedShareFiles
import com.fileapex.domain.transfer.QueuedTransferSources.absolutePathsFromEntity
import com.fileapex.domain.transfer.QueuedTransferSources.buildDisplayLabel
import com.fileapex.domain.transfer.QueuedTransferSources.changedSourceName
import com.fileapex.domain.transfer.QueuedTransferSources.decodeDeviceIds
import com.fileapex.domain.transfer.QueuedTransferSources.decodeSources
import com.fileapex.domain.transfer.QueuedTransferSources.missingSourceName
import com.fileapex.platform.prepareLocalFileAccess
import com.fileapex.domain.transfer.QueuedTransferSources.fileSummary
import com.fileapex.domain.transfer.QueuedTransferSources.pathSummary
import com.fileapex.domain.transfer.QueuedTransferSources.sourceSummaryFromEntity
import com.fileapex.domain.transfer.QueuedTransferSources.toSnapshot
import com.fileapex.util.logFailureOnce

/**
 * Persists deferred outbound transfers (source paths only) and drains them when peers
 * become reachable on any route. All sends still go through [TransferManager].
 */
class TransferQueueCoordinator(
    private val dao: PendingTransferDao,
    private val deviceRepository: DeviceRepository,
    private val transferManager: TransferManager,
    private val presenceMonitor: PeerPresenceMonitor,
    private val scope: CoroutineScope,
    private val filePush: FileWaitingPush,
    private val stagedFiles: StagedShareFiles
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val drainMutex = Mutex()
    private var drainWatcherStarted = false
    private var pendingDrainJob: Job? = null
    /** Rows with a send in flight; each runs on its own so a slow one never holds up the rest. */
    private val claimedRows = concurrentSet<String>()
    private val sendingJobs = ConcurrentHashMap<String, Job>()
    private val removalRequested = concurrentSet<String>()
    private val targets = QueueTargets(deviceRepository, transferManager, presenceMonitor)
    private val abandonedRow = AbandonedQueueRow(
        reachable = { ids -> targets.resolve(ids, userStarted = false).map { it.second } },
        discard = transferManager::discardPartialSend
    )

    private val refusals = QueueRefusals()
    private val settlement = QueueRowSettlement(dao, refusals, ::deviceNames)

    val pendingItems: Flow<List<PendingTransferItem>> =
        dao.observeAll().map { rows -> rows.mapNotNull { it.toUiItem() } }

    /** Queued + in-flight drain attempts, keeps the header badge stable while sending. */
    val pendingCount: Flow<Int> = dao.observeAll().map { it.size }

    fun ensureDrainWatcher() {
        if (drainWatcherStarted) return
        drainWatcherStarted = true
        scope.launch {
            presenceMonitor.reachabilityEpochMs.collect { requestDrain() }
        }
        scope.launch {
            presenceMonitor.onlineDeviceIds.collect { requestDrain() }
        }
        scope.launch {
            TransferActivityGuard.statsFlow
                .map { it.isActive }
                .distinctUntilChanged()
                .filter { active -> !active }
                .collect { requestDrain() }
        }
    }

    fun scheduleDrain() {
        requestDrain()
    }

    private fun requestDrain() {
        pendingDrainJob?.cancel()
        pendingDrainJob = scope.launch {
            delay(DRAIN_TRIGGER_DEBOUNCE_MS)
            drainEligible()
        }
    }

    /** A send the user just asked for starts at once; only background triggers wait out the debounce. */
    private fun drainNow() {
        scope.launch { drainEligible() }
    }

    /**
     * Send to reachable peers now (LAN, Tailscale or Iroh); queue the rest until a route answers.
     */
    suspend fun sendOrQueue(
        sources: List<MultiCopySource>,
        selectedDevices: List<MultiCopyDeviceOption>,
        skipTransferPrepare: Boolean = false
    ): QueueAwareSendResult {
        transferManager.awaitReady()
        require(sources.isNotEmpty()) { AppI18n.t("select_at_least_one_file") }
        require(selectedDevices.isNotEmpty()) { AppI18n.t("select_destination_device") }

        val localDevices = selectedDevices.filter { it.isLocal }
        val remoteDevices = selectedDevices.filter { !it.isLocal }

        if (remoteDevices.isEmpty()) {
            val batch = transferManager.sendToDevices(sources, selectedDevices, skipTransferPrepare)
            return QueueAwareSendResult(batch, emptyList(), batch.summaryMessage)
        }

        val localBatch = if (localDevices.isNotEmpty()) {
            transferManager.sendToDevices(sources, localDevices, skipTransferPrepare)
        } else {
            null
        }
        // Remote sends always go through the queue: it persists across restarts, retries, and starts
        // right away when the peer is reachable, so the caller never has to wait on the transfer.
        val queuedNames = enqueueSourcesInternal(sources, remoteDevices.map { it.deviceId })
        return QueueAwareSendResult(
            batch = localBatch,
            queuedDeviceNames = queuedNames,
            message = AppI18n.t("queued_sending_background", queuedNames.joinToString(", "))
        )
    }

    suspend fun sendLocalPathsOrQueue(
        absolutePaths: List<String>,
        deviceIds: List<String>,
        skipTransferPrepare: Boolean = false
    ): QueueAwareSendResult {
        transferManager.awaitReady()
        val sources = LocalTransferTree.expandAbsolutePaths(absolutePaths)
        check(sources.isNotEmpty()) { AppI18n.t("nothing_to_send_empty_folder") }
        val options = transferManager.resolveRemoteDeviceOptionsForImmediateSend(deviceIds)
        return sendOrQueue(sources, options, skipTransferPrepare)
    }

    suspend fun enqueueLocalPaths(absolutePaths: List<String>, deviceIds: List<String>) {
        transferManager.awaitReady()
        require(absolutePaths.isNotEmpty()) { AppI18n.t("nothing_to_queue") }
        require(deviceIds.isNotEmpty()) { AppI18n.t("select_destination_device") }
        val names = deviceNames(deviceIds)
        val label = buildDisplayLabel(pathSummary(absolutePaths), names)
        insertEntity(
            sourceKind = QueuedTransferSourceKind.LocalRoots,
            sourceJson = json.encodeToString(absolutePaths),
            deviceIds = deviceIds,
            displayLabel = label
        )
    }

    /** A row that is sending is cancelled first; its staging files are deleted once the send unwinds. */
    suspend fun remove(id: String) {
        val entity = dao.getById(id) ?: return
        val job = sendingJobs[id]
        if (job != null) {
            removalRequested += id
            TransferActivityGuard.cancelOwner(id)
            job.cancel()
            return
        }
        abandon(entity)
    }

    fun cancelSending(id: String): Boolean {
        val job = sendingJobs[id] ?: return false
        TransferActivityGuard.cancelOwner(id)
        job.cancel()
        return true
    }

    suspend fun togglePauseAll(): Boolean? =
        toggleQueuePauseAll(dao, ::cancelSending, ::scheduleDrain, QueueErrors.USER_CANCELLED)

    /** Re-queues a paused or failed row and drains immediately, skipping the retry backoff. */
    suspend fun retryNow(id: String) {
        val entity = dao.getById(id) ?: return
        if (entity.status == PendingTransferStatus.Sending.name) return
        dao.upsert(
            entity.copy(
                status = PendingTransferStatus.Queued.name,
                lastError = null,
                lastAttemptEpochMs = 0L
            )
        )
        scheduleDrain()
    }

    /**
     * Claims every queued row and starts each on its own coroutine. Returns once they are started, so
     * a new row never waits behind a slow one; [TransferRuntime.streamBudget] still caps the sockets.
     */
    suspend fun drainEligible() {
        drainMutex.withLock {
            expireOldRows()
            recoverStaleSendingRows()
            for (entity in dao.listByStatus(PendingTransferStatus.Queued.name)) {
                if (!claimedRows.add(entity.id)) continue
                scope.launch {
                    try {
                        drainOne(entity)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        println("TransferQueue: row ${entity.id} failed - ${error.message}")
                    } finally {
                        claimedRows.remove(entity.id)
                    }
                }
            }
        }
    }

    /** A row that never got delivered stops waiting after a day; the user can still cancel earlier. */
    private suspend fun expireOldRows() {
        val cutoff = TimeUtils.now() - QUEUE_MAX_AGE_MS
        for (entity in dao.listCreatedBefore(cutoff)) {
            if (entity.id in claimedRows) continue
            println("TransferQueue: expired queued item ${entity.id} after 24 hours")
            abandon(entity)
        }
    }

    private suspend fun recoverStaleSendingRows() {
        val sending = dao.listByStatus(PendingTransferStatus.Sending.name)
        for (entity in sending) {
            if (entity.id in claimedRows) continue
            dao.upsert(
                entity.copy(
                    status = PendingTransferStatus.Queued.name,
                    lastError = entity.lastError ?: AppI18n.t("send_did_not_finish_retrying")
                )
            )
        }
    }

    private suspend fun pauseRow(entity: PendingTransferEntity, reason: String, now: Long) =
        dao.upsert(entity.copy(status = PendingTransferStatus.Paused.name, lastError = reason, lastAttemptEpochMs = now))

    private suspend fun drainOne(entity: PendingTransferEntity) {
        if (refusals.mustWait(entity.id, entity.lastAttemptEpochMs)) return
        val now = TimeUtils.now()
        val pendingIds = decodeDeviceIds(entity.pendingDeviceIdsJson)
        if (pendingIds.isEmpty()) {
            deleteQueueItem(entity)
            return
        }
        val sources = decodeSources(entity) { healed -> scope.launch { dao.upsert(healed) } } ?: run {
            deleteQueueItem(entity)
            return
        }
        QueuedTransferSources.prepareLocalSources(entity) { prepareLocalFileAccess(it) }
        missingSourceName(entity)?.let { name ->
            pauseRow(entity, AppI18n.t("queued_source_missing", name), now)
            return
        }
        if (sources.isEmpty()) {
            deleteQueueItem(entity)
            return
        }
        changedSourceName(entity)?.let { name ->
            pauseRow(entity, AppI18n.t("queued_source_changed", name), now)
            return
        }

        val driveReady = DriveRelayPolicy.ensureReadyForSend() && DriveRelayPolicy.canSend()
        val reachabilityMap = presenceMonitor.reachabilityEpochMs.value
        val hasFreshSignal = pendingIds.any { id ->
            (reachabilityMap[id] ?: 0L) > entity.lastAttemptEpochMs
        }
        val pendingOnlineOrFresh = hasFreshSignal || pendingIds.any { targets.isOnline(it) }
        val grantJustCompleted = QueueErrors.isWaitingDriveGrant(entity.lastError) && driveReady
        if (entity.lastAttemptEpochMs > 0L &&
            now - entity.lastAttemptEpochMs < TransferQueueRoutePolicy.DRIVE_RETRY_MS &&
            !pendingOnlineOrFresh &&
            !grantJustCompleted
        ) {
            return
        }

        announceWaiting(entity.id, pendingIds.filterNot { targets.isOnline(it) })
        // Off the LAN, a tailnet endpoint is still a direct path; Drive is only for peers with none.
        val routableTargets = if (presenceMonitor.canAttemptRoutes()) {
            targets.resolve(pendingIds, TransferQueueRoutePolicy.mayProbeOfflinePeer(entity.lastAttemptEpochMs))
        } else {
            emptyList()
        }
        // Asking the devices takes seconds, in which the owner may have removed or paused the row.
        if (dao.getById(entity.id)?.status != PendingTransferStatus.Queued.name) return
        val routableIds = routableTargets.map { it.first }
        announceWaiting(entity.id, pendingIds - routableIds.toSet())
        val driveAccountLinked = FileApexServices.settings.googleAccount.linked.value
        val offLanIds = if (driveAccountLinked) pendingIds.filter { it !in routableIds.toSet() && targets.receivesThroughDrive(it) } else emptyList()
        if (!TransferQueueRoutePolicy.shouldAttempt(routableTargets.size, offLanIds.size, driveAccountLinked)) {
            // The first try is used up: from here on the row waits until a device reports back.
            if (pendingIds.any { targets.mustAnswer(it) }) {
                dao.upsert(entity.copy(lastAttemptEpochMs = now))
                if (pendingIds.any { targets.isOnline(it) }) scheduleDrain()
            }
            return
        }

        dao.upsert(
            entity.copy(
                status = PendingTransferStatus.Sending.name,
                lastAttemptEpochMs = TimeUtils.now(),
                attemptCount = entity.attemptCount + 1
            )
        )

        val delivered = mutableSetOf<String>()
        val left = mutableListOf<QueueRemainder>()
        val unreachable = mutableSetOf<String>()
        var lastError: String? = null

        var userCancelled = false
        if (offLanIds.isNotEmpty()) {
            driveLog("queue drain via Drive for ${offLanIds.size} off-LAN destination(s)")
            val outcome = try {
                sendTracked(entity.id) { relayOrQueueOffLan(sources, offLanIds) }
            } catch (cancelled: TransferCancelledException) {
                userCancelled = true
                null
            }
            if (outcome != null) {
                delivered += outcome.relayedIds
                if (outcome.queueReason == "drive_not_ready") {
                    startDriveGrantIfNeeded()
                    lastError = QueueErrors.WAITING_DRIVE_GRANT
                } else if (outcome.queueIds.isNotEmpty()) {
                    lastError = outcome.explanation ?: AppI18n.t("drive_relay_did_not_finish")
                }
            }
        }

        if (!userCancelled && routableTargets.isNotEmpty()) {
            val attempt = try {
                sendTracked(entity.id) { attemptDirect(entity, sources, routableTargets) }
            } catch (cancelled: TransferCancelledException) {
                userCancelled = true
                null
            }
            if (attempt != null) {
                delivered += attempt.delivered
                left += attempt.remainders.filterNot { it.justWaits }
                lastError = attempt.remainders.firstOrNull { it.justWaits }?.reason ?: lastError
                for (remainder in attempt.remainders.filter { it.ending == QueueRemainder.Ending.Unreachable }) {
                    val host = routableTargets.first { it.first == remainder.deviceId }.second.host
                    deviceRepository.getDevice(remainder.deviceId)?.let { presenceMonitor.reportRouteFailure(it, host) }
                }
                unreachable += attempt.remainders.filter { it.ending == QueueRemainder.Ending.Unreachable }.map { it.deviceId }
            }
        }

        filePush.reached(delivered + left.filter { it.someArrived }.map { it.deviceId })
        val stillPending = pendingIds.filter { it !in delivered }
        val removed = removalRequested.remove(entity.id)
        if (stillPending.isEmpty()) {
            deleteQueueItem(entity)
            return
        }
        if (removed || (userCancelled && TransferActivityGuard.consumeRemoveFromDrive())) {
            abandon(entity.copy(attemptCount = entity.attemptCount + 1), stillPending)
            return
        }
        if (userCancelled) {
            dao.upsert(
                entity.copy(
                    status = PendingTransferStatus.Paused.name,
                    pendingDeviceIdsJson = json.encodeToString(stillPending),
                    displayLabel = buildDisplayLabel(sourceSummaryFromEntity(entity), deviceNames(stillPending)),
                    lastError = QueueErrors.USER_CANCELLED,
                    lastAttemptEpochMs = now,
                    attemptCount = entity.attemptCount + 1
                )
            )
            return
        }
        val moved = settlement.settle(entity, now, stillPending - left.map { it.deviceId }.toSet(), lastError, left)
        stagedFiles.release(absolutePathsFromEntity(entity))
        discardOldParts(entity.id, moved, routableTargets.toMap())
        announceWaiting(entity.id, stillPending.filter { it in unreachable })
        TransferQueueRoutePolicy.retryDelayMs(stillPending, unreachable, offLanIds, QueueErrors.isWaitingDriveGrant(lastError))?.let(::drainAfter)
        if (left.any { it.ending == QueueRemainder.Ending.Refused }) drainAfter(QueueRefusals.RETRY_MS)
    }

    private suspend fun attemptDirect(
        entity: PendingTransferEntity,
        queued: List<MultiCopySource>,
        targets: List<Pair<String, MultiCopyDeviceOption>>
    ): QueueAttempt {
        val ids = targets.map { it.first }
        return try {
            val sources = transferManager.relistFolders(queued)
            val batch = transferManager.sendToDevices(sources, targets.map { it.second }, skipTransferPrepare = false, transferKey = entity.id)
            QueueAttempt.of(sources, batch.results, ids)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error is TransferCancelledException) throw error
            logFailureOnce("TransferQueueCoordinator: sending a queued item", error)
            QueueAttempt.failed(queued, ids, error.message ?: AppI18n.t("send_failed_all_destinations"))
        }
    }

    /** What a device refused now belongs to another row, so the receiver may drop the parts of the old one. */
    private fun discardOldParts(oldRowId: String, moved: List<QueueRemainder>, options: Map<String, MultiCopyDeviceOption>) {
        for (remainder in moved.filter { it.ending == QueueRemainder.Ending.Refused }) {
            val option = options[remainder.deviceId] ?: continue
            scope.launch { transferManager.discardPartialSend(remainder.missing, listOf(option), oldRowId) }
        }
    }

    private fun drainAfter(waitMs: Long) {
        scope.launch {
            delay(waitMs)
            scheduleDrain()
        }
    }

    /** On its own, so a slow relay never holds up the send to the other devices of the row. */
    private fun announceWaiting(rowId: String, unreachableIds: List<String>) {
        if (unreachableIds.isEmpty()) return
        scope.launch { filePush.announce(rowId, unreachableIds) }
    }

    private suspend fun <T> sendTracked(id: String, block: suspend () -> T): T = coroutineScope {
        val work = async(TransferOwner(id)) { block() }
        sendingJobs[id] = work
        try {
            work.await()
        } catch (cancelled: CancellationException) {
            if (work.isCancelled && currentCoroutineContext().isActive) throw TransferCancelledException()
            throw cancelled
        } finally {
            sendingJobs.remove(id, work)
        }
    }

    suspend fun enqueueSources(
        sources: List<MultiCopySource>,
        deviceIds: List<String>
    ): List<String> = enqueueSourcesInternal(sources, deviceIds)

    private suspend fun enqueueSourcesInternal(
        sources: List<MultiCopySource>,
        deviceIds: List<String>
    ): List<String> {
        if (deviceIds.isEmpty()) return emptyList()
        val names = deviceNames(deviceIds)
        val snapshots = sources.map { it.toSnapshot() }
        val label = buildDisplayLabel(fileSummary(sources), names)
        insertEntity(
            sourceKind = QueuedTransferSourceKind.Sources,
            sourceJson = json.encodeToString(snapshots),
            deviceIds = deviceIds,
            displayLabel = label
        )
        return names
    }

    private suspend fun insertEntity(
        sourceKind: QueuedTransferSourceKind,
        sourceJson: String,
        deviceIds: List<String>,
        displayLabel: String
    ) {
        dao.upsert(
            PendingTransferEntity(
                id = generateDeviceId(),
                createdAtEpochMs = TimeUtils.now(),
                status = PendingTransferStatus.Queued.name,
                sourceKind = sourceKind.name,
                sourceJson = sourceJson,
                pendingDeviceIdsJson = json.encodeToString(deviceIds),
                displayLabel = displayLabel
            )
        )
        drainNow()
    }

    private suspend fun deviceNames(deviceIds: List<String>): List<String> =
        deviceIds.map { id ->
            deviceRepository.getDevice(id)?.deviceName ?: id
        }

    private data class OffLanRelayOutcome(
        val relayedNames: List<String>,
        val relayedIds: List<String> = emptyList(),
        val queueIds: List<String>,
        val desktopPendingNames: List<String>,
        val queueReason: String? = null,
        val explanation: String? = null
    )

    private suspend fun relayOrQueueOffLan(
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

    private fun PendingTransferEntity.toUiItem(): PendingTransferItem? {
        val statusEnum = cancellableCatching("reading a queued transfer status") { PendingTransferStatus.valueOf(status) }.getOrNull()
            ?: return null

        val pendingIds = decodeDeviceIds(pendingDeviceIdsJson)
        val targetLabel = displayLabel.substringAfter(" → ", "devices")
        return PendingTransferItem(
            id = id,
            createdAtEpochMs = createdAtEpochMs,
            displayLabel = displayLabel,
            pendingDeviceIds = pendingIds,
            pendingDeviceNames = listOf(targetLabel),
            sourceSummary = sourceSummaryFromEntity(this),
            lastError = QueueErrors.localized(lastError),
            isSending = statusEnum == PendingTransferStatus.Sending,
            isPaused = statusEnum == PendingTransferStatus.Paused
        )
    }

    /** The row is dropped before it is delivered. The receivers hear of it afterwards, so nobody waits for them here. */
    private suspend fun abandon(entity: PendingTransferEntity, waitingIds: List<String> = decodeDeviceIds(entity.pendingDeviceIdsJson)) {
        val sources = decodeSources(entity) {}.orEmpty()
        deleteQueueItem(entity)
        scope.launch { abandonedRow.tellReceivers(entity, sources, waitingIds) }
    }

    private suspend fun deleteQueueItem(entity: PendingTransferEntity) {
        val paths = absolutePathsFromEntity(entity)
        DriveRelaySender.discardUploadsFor(paths)
        dao.deleteById(entity.id)
        refusals.forget(entity.id)
        stagedFiles.release(paths)
    }

    companion object {
        private const val DRAIN_TRIGGER_DEBOUNCE_MS = 750L
        private const val QUEUE_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    }
}

