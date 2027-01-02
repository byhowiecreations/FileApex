package com.fileapex.data.bulletin

import com.fileapex.concurrent.ConcurrentHashMap
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.cloud.FcmWakeCoordinator
import com.fileapex.util.AddressRedaction
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.presence.RouteUse
import com.fileapex.network.PeerLanHttpPolicy
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.platform.textContainsWebUrl
import com.fileapex.util.PerKeyRunner
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

class BulletinBoardSyncEngine(
    private val database: com.fileapex.data.db.FileApexDatabase,
    private val repository: BulletinBoardRepository,
    private val scope: CoroutineScope,
    private val cloudPush: BulletinCloudPush = BulletinCloudPush(),
    private val isOnline: (PairedDeviceEntity) -> Boolean = { FileApexServices.presenceMonitor.isDeviceOnline(it) }
) {
    private val monitor = Lock()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val drainRunner = PerKeyRunner(scope)
    private val pullRunner = PerKeyRunner(scope)
    private val peerBackoff = BulletinPeerBackoff()
    private val messageDao = database.messageDao()
    private val tombstoneDao = database.tombstoneDao()
    private val flagDao = database.messageFlagDao()
    private val checklistDao = database.checklistItemDao()
    private val items = BulletinSyncItems(repository)
    private val outboxDao = database.outboxDao()
    private val processedPacketDao = database.processedPacketDao()
    private val transactionDao = database.transactionDao()
    private val signing = BulletinItemSigning.forApp(database, json)
    private val changeRows = BulletinChangeRows(database, items, signing)

    @Volatile
    private var drainWatcherStarted = false
    @Volatile
    private var drainQueued = false
    private var pendingDrainJob: Job? = null
    private var maintenanceJob: Job? = null
    private val drainScheduleLock = Lock()

    fun ensureStarted() {
        monitor.withLock {
            if (drainWatcherStarted) return
            drainWatcherStarted = true
            scope.launch { cancellableCatching("BulletinBoardSyncEngine ensureStarted") { latestChange() } }
            scope.launch {
                FileApexServices.presenceMonitor.reachabilityEpochMs.collect { requestDrain() }
            }
            scope.launch {
                var previous = emptySet<String>()
                FileApexServices.presenceMonitor.onlineDeviceIds.collect { online ->
                    // A device that just came back is tried at once, however long it failed while it was away.
                    (online - previous).forEach { peerBackoff.reset(it) }
                    previous = online
                    requestDrain()
                }
            }
            maintenanceJob = scope.launch {
                while (true) {
                    delay(MAINTENANCE_INTERVAL_MS)
                    runMaintenance()
                }
            }
        }
    }

    /** An offline peer that can pull a delta gets nothing queued; it asks for what it missed when it is back. */
    private fun shouldQueueFor(peer: PairedDeviceEntity): Boolean =
        BulletinDelta.queueForPeer(
            supportsDelta = BulletinDelta.supportedBy(peer.clientVersion, peer.clientVersionCode),
            isOnline = isOnline(peer)
        )

    /** Latest change in this board on this device's clock; sent on every health answer. */
    suspend fun latestChange(): Long =
        maxOf(messageDao.latestChange(), tombstoneDao.latestChange(), flagDao.latestChange(), checklistDao.latestChange()).also { BulletinStampClock.shared.observe(it) }

    /** One page of what changed since [since] (everything when it is 0, stale or from before a reset). */
    suspend fun buildDelta(since: Long, nowMs: Long = TimeUtils.now()): BulletinDeltaResponse {
        val latest = latestChange()
        val snapshot = BulletinDelta.isSnapshot(since, latest, nowMs)
        val from = if (snapshot) 0L else since
        val page = BulletinDelta.page(changeRows.since(from, firstPull = BulletinDelta.isFirstPull(since)), from)
        // A finished pull is complete up to the latest change seen before the rows were read.
        val cursor = if (page.more) page.cursor else maxOf(page.cursor, latest)
        return BulletinDeltaResponse(
            batch = BulletinSyncBatch(
                packetId = "delta-" + TimeUtils.now() + "-" + (1000..9999).random(),
                originDeviceId = loadLocalIdentity().deviceId,
                items = page.items
            ),
            cursor = cursor,
            more = page.more,
            snapshot = snapshot
        )
    }

    private val lastPullAttemptMs = ConcurrentHashMap<String, Long>()

    /** A health answer showed [peerVersion]; pull the difference when it is ahead of what we have from that peer. */
    fun onPeerBulletinVersion(peer: PairedDeviceEntity, peerVersion: Long) {
        if (!BulletinDelta.supportedBy(peer.clientVersion, peer.clientVersionCode)) return
        val cursor = FileApexServices.settings.bulletin.deltaCursor(peer.deviceId)
        when (BulletinDelta.pullAction(peerVersion, cursor, FileApexServices.settings.bulletin.hasBackfilled())) {
            BulletinDelta.PullAction.Skip -> return
            BulletinDelta.PullAction.Adopt -> { FileApexServices.settings.bulletin.setDeltaCursor(peer.deviceId, peerVersion); return }
            BulletinDelta.PullAction.Pull -> Unit
        }
        val now = TimeUtils.now()
        val last = lastPullAttemptMs[peer.deviceId] ?: 0L
        if (now - last < PULL_RETRY_MS) return
        lastPullAttemptMs[peer.deviceId] = now
        pullRunner.launch(peer.deviceId) {
            cancellableCatching { pullFrom(peer) }
                .onFailure { println("BulletinBoardSyncEngine: delta pull from ${peer.deviceId} failed - ${AddressRedaction.redact(it.message.orEmpty())}") }
        }
    }

    private suspend fun pullFrom(peer: PairedDeviceEntity) {
        val route = FileApexServices.presenceMonitor.endpointIfOnline(peer, RouteUse.Bulk) ?: return
        var cursor = FileApexServices.settings.bulletin.deltaCursor(peer.deviceId)
        repeat(MAX_DELTA_PAGES) {
            val response = FileApexServices.client.bulletin.fetchBulletinDelta(route.host, route.port, cursor)
            processIncomingBatch(response.batch)
            cursor = response.cursor
            FileApexServices.settings.bulletin.setDeltaCursor(peer.deviceId, cursor)
            if (!response.more) return
        }
    }

    suspend fun publishMessage(message: MessageEntity) = publishMessages(listOf(message))

    suspend fun publishMessages(messages: List<MessageEntity>) {
        publish(BulletinPayloadType.MESSAGE, messages.map { it.id })
    }

    suspend fun publishTombstone(messageId: String) = publishTombstones(listOf(messageId))

    suspend fun publishTombstones(messageIds: List<String>) {
        publish(BulletinPayloadType.TOMBSTONE, messageIds)
        FcmWakeCoordinator.dispatchPresenceWakeToLinkedPeers()
    }

    /** A new or changed checklist line goes out like a flag does. */
    suspend fun publishChecklistItem(item: ChecklistItemEntity) = publishToNewPeers(BulletinPayloadType.CHECKLIST_ITEM, listOf(item.itemId))

    /** A lock or unlock goes to every device that understands flags at once; devices that are away pull it later. */
    suspend fun publishFlag(flag: MessageFlagEntity) = publishFlags(listOf(flag))

    suspend fun publishFlags(flags: List<MessageFlagEntity>) = publishToNewPeers(BulletinPayloadType.FLAG, flags.map { it.flagId })

    private suspend fun publishToNewPeers(payloadType: Int, payloadIds: List<String>) {
        if (publish(payloadType, payloadIds) { BulletinFlags.supportedBy(it.clientVersionCode) }) FcmWakeCoordinator.dispatchPresenceWakeToLinkedPeers()
    }

    private suspend fun boardPeers(): List<PairedDeviceEntity> {
        val selfId = loadLocalIdentity().deviceId
        return FileApexServices.deviceRepositoryOrNull()?.listDevices().orEmpty()
            .filter { it.deviceId != selfId && BulletinBoardPolicy.takesPartInBulletin(it) && it.supportsBulletinSync() }
    }

    /** Queues the rows for the devices that are reachable and sends them through Google to the others; false when nothing was queued. */
    private suspend fun publish(payloadType: Int, payloadIds: List<String>, understands: (PairedDeviceEntity) -> Boolean = { true }): Boolean {
        val (reachable, away) = boardPeers().filter(understands).partition(::shouldQueueFor)
        if (away.isNotEmpty()) {
            val items = payloadIds.mapNotNull { wireItem(payloadType, it) }
            if (items.isNotEmpty()) scope.launch(Dispatchers.IO) { cloudPush.push(away, items) }
        }
        if (reachable.isEmpty()) return false
        repository.enqueueOutboxForAllPeers(payloadType, payloadIds, reachable.map { it.deviceId })
        reachable.forEach { peerBackoff.reset(it.deviceId) }
        requestDrain()
        return true
    }

    suspend fun publishRetractByKind(originDeviceId: String, contentType: Int, deletedAt: Long) {
        val bulletinPeers = boardPeers().filter(::shouldQueueFor)
        if (bulletinPeers.isEmpty()) return
        val payload = BulletinRetractByKindPayload(
            originDeviceId = originDeviceId,
            contentType = contentType,
            deletedAt = deletedAt
        )
        val payloadId = BulletinMessageKind.retractPayloadId(originDeviceId, contentType)
        repository.rememberRetractByKind(payload)
        repository.enqueueOutboxForAllPeers(
            payloadType = BulletinPayloadType.RETRACT_BY_KIND,
            payloadIds = listOf(payloadId),
            peerIds = bulletinPeers.map { it.deviceId }
        )
        bulletinPeers.forEach { peerBackoff.reset(it.deviceId) }
        requestDrain()
        FcmWakeCoordinator.dispatchPresenceWakeToLinkedPeers()
    }

    suspend fun onDevicePairingComplete(peer: PairedDeviceEntity) {
        val selfId = loadLocalIdentity().deviceId
        if (peer.deviceId.isBlank() || peer.deviceId == selfId) return
        if (!BulletinBoardPolicy.takesPartInBulletin(peer)) return
        if (!peer.supportsBulletinSync()) return
        val outboxEntries = BulletinPairingResend.entries(
            peer = peer,
            messageIds = messageDao.getActiveOnce()
                .filter { BulletinIngestPolicy.sendsOnPairing(it.timestamp, it.isPinned, TimeUtils.now()) }
                .map { it.id },
            flags = flagDao.getOnLiveMessages(),
            lines = checklistDao.getOnLiveMessages(),
            now = TimeUtils.now()
        )
        if (outboxEntries.isNotEmpty()) {
            transactionDao.insertOutboxEntries(outboxEntries)
            peerBackoff.reset(peer.deviceId)
            requestDrain()
        }
    }

    suspend fun ingestSharedText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val link = textContainsWebUrl(trimmed)
        val message = repository.ingestLocalText(trimmed, link = link)
        publishMessage(message)
    }

    /** Posts files handed to the board together: one post, or one set when there are several. */
    suspend fun ingestSharedFiles(files: List<BulletinPostFile>, caption: String = "") =
        publishMessages(repository.ingestLocalFiles(files, caption))

    suspend fun processIncomingBatch(batch: BulletinSyncBatch): BulletinSyncAck {
        if (processedPacketDao.countById(batch.packetId) > 0) {
            return BulletinSyncAck(
                packetId = batch.packetId,
                originDeviceId = loadLocalIdentity().deviceId,
                acceptedPayloadIds = emptyList()
            )
        }
        val (accepted, signed) = mutableListOf<String>() to mutableListOf<BulletinSyncItem>()
        val incomingMessages = mutableListOf<MessageEntity>()
        val incomingTombstones = mutableListOf<TombstoneEntity>()
        val incomingFlags = mutableListOf<MessageFlagEntity>()
        val incomingItems = mutableListOf<ChecklistItemEntity>()
        val remotePurgeMessageIds = mutableListOf<String>()
        val kindRetractedMessageIds = mutableListOf<String>()
        for (item in batch.items) {
            if (tombstoneDao.countById(item.payloadId) > 0 && item.payloadType == BulletinPayloadType.MESSAGE) continue
            if (item.retractsForAnUntrustedDevice(json) || signing.check(item) == BulletinItemSigning.Verdict.Refuse) { accepted += item.payloadId; continue }
            signed += item
            when (item.payloadType) {
                BulletinPayloadType.MESSAGE -> {
                    val payload = json.decodeFromString<BulletinMessagePayload>(item.body)
                    if (tombstoneDao.countById(payload.id) > 0) continue
                    if (!BulletinIngestPolicy.storesPeerPost(payload.timestamp, payload.isPinned, TimeUtils.now())) { accepted += item.payloadId; continue }
                    val post = payload.toEntity(repository.stripRemoteLocalPath(payload.content, payload.contentType))
                    if (!post.isBlankRow()) incomingMessages += post
                    accepted += item.payloadId
                }
                BulletinPayloadType.TOMBSTONE -> {
                    val payload = json.decodeFromString<BulletinTombstonePayload>(item.body)
                    incomingTombstones += TombstoneEntity(
                        id = payload.id,
                        deletedAt = payload.deletedAt,
                        originDeviceId = payload.originDeviceId,
                        remotePurge = payload.remotePurge
                    )
                    if (payload.remotePurge) {
                        remotePurgeMessageIds += payload.id
                    }
                    accepted += item.payloadId
                }
                BulletinPayloadType.CHECKLIST_ITEM -> {
                    incomingItems += BulletinChecklist.fromPayload(json.decodeFromString<BulletinChecklistItemPayload>(item.body))
                    accepted += item.payloadId
                }
                BulletinPayloadType.FLAG -> {
                    incomingFlags += BulletinFlags.fromPayload(json.decodeFromString<BulletinFlagPayload>(item.body))
                    accepted += item.payloadId
                }
                BulletinPayloadType.RETRACT_BY_KIND -> {
                    val payload = json.decodeFromString<BulletinRetractByKindPayload>(item.body)
                    kindRetractedMessageIds += repository.applyRetractByKind(
                        originDeviceId = payload.originDeviceId,
                        contentType = payload.contentType,
                        deletedAt = payload.deletedAt
                    )
                    accepted += item.payloadId
                }
            }
        }
        val joinedAt = database.membershipDao().joinedAt()
        val newestOnBoard = messageDao.newestTimestamp()
        val newlyArrived = incomingMessages.filter { messageDao.getById(it.id) == null }
        transactionDao.ingestSyncBatch(
            messages = incomingMessages,
            tombstones = incomingTombstones,
            packet = ProcessedPacketEntity(
                packetId = batch.packetId,
                processedAt = TimeUtils.now()
            ),
            flags = incomingFlags,
            checklistItems = incomingItems
        )
        signed.forEach { signing.rememberIfCurrent(it, database, items) }
        for (messageId in remotePurgeMessageIds.distinct()) {
            val msg = repository.getMessage(messageId)
            if (msg != null && msg.isPinned) continue
            BulletinRemoteFilePurgeHandler.handle(messageId)
        }
        if (newlyArrived.isNotEmpty() || incomingTombstones.isNotEmpty()) {
            FileApexServices.noteRepository.onPeerBulletinBatchIngested(
                newlyArrived,
                incomingTombstones,
                joinedAt,
                newestOnBoard
            )
        }
        if (kindRetractedMessageIds.isNotEmpty()) {
            FileApexServices.noteRepository.onPeerBulletinKindRetracted(kindRetractedMessageIds)
        }
        return BulletinSyncAck(
            packetId = batch.packetId,
            originDeviceId = loadLocalIdentity().deviceId,
            acceptedPayloadIds = accepted.distinct()
        )
    }

    suspend fun processIncomingAck(ack: BulletinSyncAck) {
        transactionDao.applyAck(ack.originDeviceId, ack.acceptedPayloadIds.distinct())
    }

    suspend fun requestFullFile(messageId: String): String? {
        val message = repository.getMessage(messageId) ?: return null
        val meta = repository.decodeFileMetadata(message) ?: return null
        if (!meta.localPath.isNullOrBlank() && kotlinx.io.files.SystemFileSystem.exists(
                kotlinx.io.files.Path(meta.localPath)
            )
        ) {
            return meta.localPath
        }
        val originId = meta.originNode.ifBlank { message.originDeviceId }
        val origin = FileApexServices.deviceRepositoryOrNull()?.getDevice(originId)
            ?: FileApexServices.deviceRepositoryOrNull()?.getDevice(message.originDeviceId)
            ?: return null
        val route = FileApexServices.presenceMonitor.probeNow(origin, RouteUse.Bulk)
        val host = route?.host ?: origin.lastKnownIp
        val port = route?.port ?: origin.port
        if (host.isBlank() || port <= 0) return null
        ServerLifecycleManager.ensureRunning()
        return cancellableCatching {
            FileApexServices.client.bulletin.downloadBulletinFile(
                host = host,
                port = port,
                messageId = messageId,
                fileName = meta.fileName,
                expectedSha256 = meta.sha256,
                expectedSizeBytes = meta.sizeBytes
            )
        }.onFailure { println("BulletinBoardSyncEngine: file pull from ${origin.deviceId} failed - ${AddressRedaction.redact(it.message.orEmpty())}") }
            .getOrNull()?.also { localPath -> repository.bindLocalPath(messageId, localPath) }
    }

    private fun requestDrain() {
        drainQueued = true
        drainScheduleLock.withLock {
            val running = pendingDrainJob
            if (running != null && running.isActive) return
            pendingDrainJob = scope.launch {
                try {
                    do {
                        drainQueued = false
                        delay(DRAIN_DEBOUNCE_MS)
                        drainOutbox()
                    } while (drainQueued)
                } finally {
                    drainScheduleLock.withLock {
                        pendingDrainJob = null
                    }
                    if (drainQueued) requestDrain()
                }
            }
        }
    }

    /**
     * Starts one drain per device that has something queued. Nothing here waits on the network: every device is its
     * own job, so a dead or slow device never delays another device or the next post.
     */
    fun drainOutbox() {
        scope.launch(Dispatchers.IO) {
            if (outboxDao.count() == 0) return@launch
            repository.pruneStaleOutbox()
            val selfId = loadLocalIdentity().deviceId
            val devices = FileApexServices.deviceRepositoryOrNull()?.listDevices().orEmpty()
            for (device in devices) {
                if (device.deviceId == selfId || !BulletinBoardPolicy.takesPartInBulletin(device)) continue
                if (!device.supportsBulletinSync()) continue
                drainRunner.launch(device.deviceId) { drainDevice(device) }
            }
        }
    }

    private suspend fun drainDevice(device: PairedDeviceEntity) {
        if (!peerBackoff.canAttempt(device.deviceId, TimeUtils.now())) return
        val entries = repository.getOutboxForDevice(device.deviceId, BulletinBoardPolicy.SYNC_BATCH_LIMIT)
        if (entries.isEmpty()) return
        val route = FileApexServices.presenceMonitor.endpointIfOnline(device)
        val host = route?.host ?: device.lastKnownIp
        val port = route?.port ?: device.port
        val attempt = BulletinOutboxDrainPolicy.shouldAttemptPeer(
            supportsBulletinSync = device.supportsBulletinSync(),
            host = host,
            port = port,
            isOnline = isOnline(device)
        )
        if (!attempt || !PeerLanHttpPolicy.canRoute(host)) {
            val untried = entries.filter { it.retryCount == 0 }
            untried.forEach { recordRetry(it) }
            return pushUntried(device, untried)
        }
        val batch = buildBatch(entries)
        if (batch.items.isEmpty()) return
        ServerLifecycleManager.ensureRunning()
        drainPeer(PeerDrainJob(device.deviceId, device.deviceName, host, port, entries, batch))
    }

    private suspend fun drainPeer(job: PeerDrainJob) {
        val targetId = job.entries.firstOrNull()?.targetDeviceId
        if (targetId != null && FileApexServices.deviceRepositoryOrNull()?.getDevice(targetId) == null) {
            for (entry in job.entries) {
                repository.removeOutboxEntry(entry.outboxId)
            }
            return
        }
        cancellableCatching {
            val ack = FileApexServices.client.bulletin.postBulletinSyncBatch(job.host, job.port, job.batch)
            processIncomingAck(ack)
            peerBackoff.onSuccess(job.deviceId)
            for (entry in job.entries) {
                if (ack.acceptedPayloadIds.contains(entry.payloadId)) {
                    repository.removeOutboxEntry(entry.outboxId)
                } else {
                    recordRetry(entry)
                }
            }
        }.onFailure { error ->
            val device = FileApexServices.deviceRepositoryOrNull()?.getDevice(job.deviceId)
            device?.let { FileApexServices.presenceMonitor.reportRouteFailure(it, job.host) }
            val delayMs = peerBackoff.onFailure(job.deviceId, TimeUtils.now())
            println(
                "BulletinBoardSyncEngine: drain to ${job.deviceName} failed - ${error.message}; " +
                    "next attempt in ${delayMs / 1000}s"
            )
            for (entry in job.entries) {
                recordRetry(entry)
            }
            device?.let { pushUntried(it, job.entries) }
            scope.launch {
                delay(delayMs)
                requestDrain()
            }
        }
    }

    /** The first time a row could not go out directly it goes through Google; it stays queued for the direct route. */
    private suspend fun pushUntried(device: PairedDeviceEntity, entries: List<OutboxEntity>) =
        cloudPush.push(listOf(device), entries.filter { it.retryCount == 0 }.mapNotNull { wireItem(it.payloadType, it.payloadId) })

    private suspend fun recordRetry(entry: OutboxEntity) {
        if (entry.retryCount + 1 >= MAX_OUTBOX_RETRIES) {
            println(
                "BulletinBoardSyncEngine: dropping outbox ${entry.payloadId} for ${entry.targetDeviceId} " +
                    "after ${entry.retryCount + 1} attempts"
            )
            repository.removeOutboxEntry(entry.outboxId)
        } else {
            outboxDao.incrementRetry(entry.outboxId)
        }
    }

    private suspend fun buildBatch(entries: List<OutboxEntity>) = BulletinSyncBatch(
        packetId = "pkt-" + TimeUtils.now() + "-" + (1000..9999).random(),
        originDeviceId = loadLocalIdentity().deviceId,
        items = entries.mapNotNull { wireItem(it.payloadType, it.payloadId) }
    )

    /** The signed item for a stored row, or null when the row is gone or blank. */
    private suspend fun wireItem(payloadType: Int, payloadId: String): BulletinSyncItem? = when (payloadType) {
        BulletinPayloadType.MESSAGE -> messageDao.getById(payloadId)?.let(items::message)
        BulletinPayloadType.TOMBSTONE -> tombstoneDao.getById(payloadId)?.let(items::tombstone)
        BulletinPayloadType.FLAG -> flagDao.get(payloadId)?.let(items::flag)
        BulletinPayloadType.CHECKLIST_ITEM -> checklistDao.get(payloadId)?.let(items::checklistItem)
        BulletinPayloadType.RETRACT_BY_KIND -> {
            val payload = repository.pendingRetractByKind(payloadId)
                ?: BulletinMessageKind.decodeRetractPayloadId(payloadId)?.let { (originDeviceId, contentType) ->
                    BulletinRetractByKindPayload(originDeviceId = originDeviceId, contentType = contentType, deletedAt = TimeUtils.now())
                }
            payload?.let { BulletinSyncItem(payloadType = payloadType, payloadId = payloadId, body = json.encodeToString(it)) }
        }
        else -> null
    }?.let { signing.attach(it) }

    private suspend fun runMaintenance() {
        cancellableCatching("BulletinBoardSyncEngine runMaintenance") {
            repository.pruneStaleOutbox()
            repository.pruneOldMessages()
            repository.sweepStagedShares()
        }
    }

    companion object {
        private const val DRAIN_DEBOUNCE_MS = 400L
        private const val MAX_OUTBOX_RETRIES = 25
        private const val MAX_DELTA_PAGES = 50
        private const val PULL_RETRY_MS = 60_000L
        private const val MAINTENANCE_INTERVAL_MS = 6L * 60 * 60 * 1000
    }
}

private data class PeerDrainJob(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val entries: List<OutboxEntity>,
    val batch: BulletinSyncBatch
)
