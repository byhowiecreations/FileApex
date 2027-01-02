package com.fileapex.cloud.drive

import com.fileapex.io.*
import com.fileapex.security.useAndWipe
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.note.NoteRecord
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferOwner
import com.fileapex.platform.DriveRelayNotifier
import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.defaultDownloadsDir
import com.fileapex.platform.generateDeviceId
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * Google Drive relay: upload, ledger, FCM pointer, download, pin, and 72-hour purge.
 */
object DriveRelayCoordinator {
    private const val DOWNLOAD_PROGRESS_INTERVAL_MS = 500L
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processedHashes = mutableSetOf<String>()
    private var cachedLedger: DriveLedger? = null
    private var cachedEtag: String? = null

    private val _pendingReceivePrompt = MutableStateFlow(false)
    val pendingReceivePrompt: StateFlow<Boolean> = _pendingReceivePrompt.asStateFlow()

    private val _pendingSendPrompt = MutableStateFlow(false)
    val pendingSendPrompt: StateFlow<Boolean> = _pendingSendPrompt.asStateFlow()

    private var pendingSendSources: List<MultiCopySource> = emptyList()
    private var pendingSendDeviceIds: List<String> = emptyList()

    fun onAppLaunch() {
        installDriveGrantRuntime()
        scope.launch {
            cancellableCatching("cleaning the Drive upload outbox") {
                DriveRelaySender.housekeeping()
            }.onFailure { error -> if (error is CancellationException) throw error }
            reconcileStoredGrant()
            applySchedulerFromSettings()
            if (DriveRelayPolicy.isRelayEnabled()) {
                DriveRelayNotifier.onDriveEnabledAndGranted()
                cancellableCatching { sweep(forceReload = true) }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        driveLogError("launch Drive sweep failed", error)
                    }
                cancellableCatching("scheduling a transfer drain after a Drive retrieve") { FileApexServices.transferQueue.scheduleDrain() }
            }
        }
    }

    private suspend fun reconcileStoredGrant() {
        if (GoogleDriveAuth.hasGrant() || !GoogleDriveAuth.hasStoredAccess()) return
        cancellableCatching {
            GoogleDriveClient.verifyRelayAccess()
            GoogleDriveAuth.markAccessVerified()
            if (!FileApexServices.settings.driveRelay.enabled.value) {
                FileApexServices.settings.driveRelay.setEnabled(true)
            }
            DriveRelayNotifier.onDriveEnabledAndGranted()
        }.onFailure { error ->
            driveLogError("stored Drive grant failed probe - keeping tokens", error)
        }
    }

    fun onLeftLocalNetwork() {
        if (DriveRelayPolicy.isRelayEnabled()) {
            DriveSyncScheduler.enqueueImmediateSweep()
        }
    }

    fun applySchedulerFromSettings() {
        if (FileApexServices.settings.driveRelay.enabled.value &&
            FileApexServices.settings.googleAccount.linked.value &&
            GoogleDriveAuth.hasGrant()
        ) {
            DriveSyncScheduler.ensureScheduled()
        } else {
            DriveSyncScheduler.cancel()
        }
    }

    fun onFcmRelayPointer() {
        if (DriveRelayPolicy.needsReceivePrompt()) {
            _pendingReceivePrompt.value = true
            return
        }
        if (!DriveRelayPolicy.canReceive()) {
            driveLog("FCM Drive pointer ignored - relay not ready to receive")
            return
        }
        DriveSyncScheduler.enqueueImmediateSweep()
    }

    fun acknowledgeReceivePrompt() {
        FileApexServices.settings.cellular.setReceivePromptAcknowledged(true)
        _pendingReceivePrompt.value = false
        DriveSyncScheduler.enqueueImmediateSweep()
    }

    fun dismissReceivePrompt() {
        _pendingReceivePrompt.value = false
    }

    fun requestSendConfirmation(sources: List<MultiCopySource>, deviceIds: List<String>) {
        pendingSendSources = sources
        pendingSendDeviceIds = deviceIds
        _pendingSendPrompt.value = true
    }

    fun acknowledgeSendPrompt() {
        FileApexServices.settings.cellular.setSendPromptAcknowledged(true)
        _pendingSendPrompt.value = false
        val sources = pendingSendSources
        val deviceIds = pendingSendDeviceIds
        pendingSendSources = emptyList()
        pendingSendDeviceIds = emptyList()
        if (sources.isNotEmpty() && deviceIds.isNotEmpty()) {
            scope.launch {
                cancellableCatching { DriveRelaySender.uploadDirectTransfers(sources, deviceIds) }
                    .onSuccess { entries ->
                        DriveRelayNotifier.notifyPosted(
                            fileNames = entries.map { it.fileName }.distinct(),
                            targetNames = deviceNamesForIds(deviceIds)
                        )
                    }
                    .onFailure { error ->
                        driveLogError("confirmed send failed", error)
                        cancellableCatching {
                            FileApexServices.transferQueue.enqueueSources(sources, deviceIds)
                        }.onFailure { queueError ->
                            driveLogError("queue after Drive failure also failed", queueError)
                        }
                        DriveRelayNotifier.notifyFailed(
                            fileName = sources.firstOrNull()?.fileName.orEmpty(),
                            queued = true
                        )
                    }
            }
        }
    }

    fun dismissSendPrompt() {
        _pendingSendPrompt.value = false
        pendingSendSources = emptyList()
        pendingSendDeviceIds = emptyList()
    }

    internal suspend fun dropLedgerEntries(entryIds: Set<String>) {
        mutex.withLock {
            mutateLedger { ledger -> ledger.copy(entries = ledger.entries.filterNot { it.entryId in entryIds }) }
        }
    }

    suspend fun purgeRelayNow(): Int {
        mutex.withLock {
            val deleted = GoogleDriveClient.purgeRelayFolder()
            cachedLedger = DriveLedger()
            cachedEtag = null
            processedHashes.clear()
            driveLog("purged $deleted Drive relay file(s)")
            return deleted
        }
    }

    suspend fun sweep(forceReload: Boolean = false) {
        if (!DriveRelayPolicy.canReceive() && !DriveRelayPolicy.isRelayEnabled()) {
            driveLog("sweep skipped - relay not enabled")
            return
        }
        if (!GoogleDriveAuth.hasGrant()) {
            driveLog("sweep skipped - no Drive grant")
            return
        }
        val retries = if (forceReload) DriveRelayPolicy.RECEIVE_RETRIES else 0
        var attempt = 0
        while (true) {
            val error = cancellableCatching { sweepOnce(forceReload) }.exceptionOrNull() ?: return
            if (error is CancellationException) throw error
            driveLogError("ledger sweep attempt ${attempt + 1} failed", error)
            if (attempt >= retries) return
            delay(DriveRelayPolicy.receiveRetryDelayMs())
            attempt += 1
        }
    }

    private suspend fun sweepOnce(forceReload: Boolean) {
        mutex.withLock {
            driveLog("sweep start forceReload=$forceReload")
            val snapshot = GoogleDriveClient.loadLedger(
                cachedEtag.takeIf { !forceReload && cachedLedger != null }
            )
            val loaded = if (snapshot.notModified) {
                cachedLedger ?: return
            } else {
                cachedLedger = snapshot.ledger
                cachedEtag = snapshot.etag
                snapshot.ledger
            }
            val selfId = loadLocalIdentity().deviceId
            var ledger = loaded
            var dirty = false
            val now = TimeUtils.now()
            val purgeEnabled = FileApexServices.settings.driveRelay.purgeAfter72Hours.value
            val inbound = ledger.entries.filter { entry ->
                entry.sourceDeviceId != selfId &&
                    (entry.targetScope == DriveLedgerScope.BROADCAST || entry.targetScope == selfId) &&
                    !entry.isRetrievedBy(selfId) &&
                    !FileApexServices.noteRepository.isRetracted(null, entry.driveFileId, entry.contentHash)
            }
            driveLog(
                "ledger entries=${ledger.entries.size} inbound=${inbound.size} self=$selfId"
            )
            if (DriveRelayPolicy.needsReceivePrompt() && inbound.isNotEmpty()) {
                _pendingReceivePrompt.value = true
                return
            }
            if (DriveRelayPolicy.canReceive()) {
                if (inbound.isNotEmpty()) {
                    driveLog("retrieving ${inbound.size} Drive file(s)")
                }
                val retrievedNames = mutableListOf<String>()
                val goneIds = mutableSetOf<String>()
                for (entry in inbound) {
                    val key = "${entry.entryId}:${selfId}"
                    if (key in processedHashes) continue
                    val result = retrieveWithRetries(entry)
                    if (result == RetrieveResult.CANCELLED) {
                        // Stays on Drive; not re-fetched until the app restarts.
                        processedHashes += key
                        continue
                    }
                    if (result == RetrieveResult.GONE) {
                        goneIds += entry.entryId
                        dirty = true
                        continue
                    }
                    if (result == RetrieveResult.OK) {
                        processedHashes += key
                        if (entry.kind == DriveLedgerKinds.FILE_TRANSFER &&
                            !FileApexServices.noteRepository.containsNoteOrChecksum(
                                entry.noteId,
                                entry.contentHash
                            )
                        ) {
                            retrievedNames += entry.fileName
                        }
                        ledger = ledger.copy(
                            entries = ledger.entries.map { current ->
                                if (current.entryId == entry.entryId) {
                                    current.markRetrieved(selfId, now)
                                } else {
                                    current
                                }
                            }
                        )
                        dirty = true
                    }
                }
                if (goneIds.isNotEmpty()) {
                    ledger = ledger.copy(
                        entries = ledger.entries.filterNot { it.entryId in goneIds }
                    )
                }
                if (retrievedNames.isNotEmpty()) {
                    DriveRelayNotifier.notifyRetrieved(retrievedNames)
                }
            }
            val retain = mutableListOf<DriveLedgerEntry>()
            for (entry in ledger.entries) {
                val expired = purgeEnabled &&
                    !entry.pinned &&
                    now - entry.uploadedAtEpochMs >= DriveRelayPolicy.PURGE_AFTER_MS
                if (expired || entry.isDirectTransferComplete()) {
                    cancellableCatching("deleting a relayed file from Drive") { GoogleDriveClient.deleteFile(entry.driveFileId) }
                    dirty = true
                } else {
                    retain += entry
                }
            }
            if (retain.size != ledger.entries.size) {
                ledger = ledger.copy(entries = retain)
                dirty = true
            }
            if (dirty) {
                val saved = cancellableCatching {
                    GoogleDriveClient.saveLedger(ledger, snapshot.etag ?: cachedEtag)
                }.getOrElse { error ->
                    if (error is DriveHttpException && error.status == 412) {
                        cachedLedger = null
                        cachedEtag = null
                    }
                    throw error
                }
                cachedLedger = saved.ledger
                cachedEtag = saved.etag
            }
        }
    }

    fun clearGrantOnUnlink() {
        GoogleDriveAuth.clearGrant()
        DriveRelaySender.discardAllUploads()
        cachedLedger = null
        cachedEtag = null
        DriveSyncScheduler.cancel()
        _pendingReceivePrompt.value = false
    }

    private suspend fun retrieveWithRetries(entry: DriveLedgerEntry): RetrieveResult {
        var attempt = 0
        while (true) {
            val result = cancellableCatching { retrieveEntry(entry) }.getOrElse { error ->
                if (error is CancellationException) throw error
                if (error is DriveHttpException && error.status == 404) {
                    driveLog("retrieve gone ${entry.fileName}")
                    return RetrieveResult.GONE
                }
                driveLogError("retrieve ${entry.entryId} attempt ${attempt + 1} failed", error)
                RetrieveResult.FAILED
            }
            if (result == RetrieveResult.OK || result == RetrieveResult.GONE ||
                result == RetrieveResult.CANCELLED || result == RetrieveResult.NO_SPACE
            ) {
                return result
            }
            if (attempt >= DriveRelayPolicy.RECEIVE_RETRIES) return RetrieveResult.FAILED
            delay(DriveRelayPolicy.receiveRetryDelayMs())
            attempt += 1
        }
    }

    private enum class DownloadOutcome { DONE, CANCELLED, CANCELLED_REMOVE }

    /**
     * Downloads [entry] with live progress and a Cancel the user can reach from the banner or the
     * queue screen. A cancel either keeps the file on Drive for later or removes it from Drive.
     */
    private suspend fun downloadWithProgress(entry: DriveLedgerEntry, partPath: String): DownloadOutcome {
        val handle = Job(currentCoroutineContext()[Job])
        TransferActivityGuard.beginTransfer(fileName = entry.fileName)
        TransferActivityGuard.beginDriveRelay()
        val unregister = TransferActivityGuard.registerCancelable(
            handle,
            currentCoroutineContext()[TransferOwner]?.id.orEmpty()
        )
        try {
            coroutineScope {
                val ticker = launch {
                    while (isActive) {
                        val have = SystemFileSystem.metadataOrNull(Path(partPath))?.size ?: 0L
                        if (entry.sizeBytes > 0L) {
                            TransferActivityGuard.updateProgress(have, entry.sizeBytes)
                        }
                        delay(DOWNLOAD_PROGRESS_INTERVAL_MS)
                    }
                }
                try {
                    withContext(handle) {
                        GoogleDriveClient.downloadToPath(entry.driveFileId, partPath, entry.sizeBytes)
                    }
                } finally {
                    ticker.cancel()
                }
            }
            return DownloadOutcome.DONE
        } catch (error: CancellationException) {
            if (handle.isCancelled && currentCoroutineContext().isActive) {
                return if (TransferActivityGuard.consumeRemoveFromDrive()) {
                    DownloadOutcome.CANCELLED_REMOVE
                } else {
                    DownloadOutcome.CANCELLED
                }
            }
            throw error
        } finally {
            unregister()
            handle.complete()
            TransferActivityGuard.endDriveRelay()
            TransferActivityGuard.endTransfer()
        }
    }

    /** Opens the file key sealed for this device, decrypts, and checks both size and SHA-256. */
    private suspend fun decryptReceived(
        entry: DriveLedgerEntry,
        encryption: DriveEntryEncryption,
        cipherPath: String,
        plainPath: String
    ): Boolean = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]
        try {
            val selfId = loadLocalIdentity().deviceId
            val wrapped = encryption.wrappedKeys[selfId]
                ?: error("no file key was sealed for this device")
            val senderKey = FileApexServices.deviceRepository.getDevice(entry.sourceDeviceId)
                ?.publicKey?.takeIf { it.isNotBlank() }
                ?: error("sender key is not known yet")
            val result = ClipboardE2ee.decrypt(wrapped, selfId, entry.sourceDeviceId, senderKey, waiting = true).useAndWipe { fileKey ->
                DriveRelayCrypto.decryptFile(
                    File(cipherPath),
                    File(plainPath),
                    fileKey
                ) { job?.ensureActive() }
            }
            check(result.plainSizeBytes == encryption.plainSizeBytes) { "decrypted size does not match" }
            check(result.plainSha256.equals(encryption.plainSha256, ignoreCase = true)) {
                "decrypted checksum does not match"
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            driveLogError("decrypt ${entry.entryId} failed", error)
            false
        }
    }

    private suspend fun retrieveEntry(entry: DriveLedgerEntry): RetrieveResult {
        val already = FileApexServices.noteRepository.existingLocalAttachment(
            noteId = entry.noteId,
            driveFileId = entry.driveFileId,
            checksum = entry.contentHash,
            fileName = entry.fileName,
            sizeBytes = entry.sizeBytes
        )
        if (!already.isNullOrBlank()) {
            driveLog("retrieve already held as note ${entry.fileName}")
            bindRetrievedNote(entry, already)
            return RetrieveResult.OK
        }
        val rawRelative = entry.relativeDestPath.ifBlank { entry.fileName }
        if (com.fileapex.util.PathUtils.hasParentSegment(rawRelative)) return RetrieveResult.FAILED
        val downloadsRoot = defaultDownloadsDir()
        val relative = com.fileapex.platform.storableRelativePath(rawRelative, downloadsRoot)
        val safeFileName = relative.substringAfterLast('/')
        val destRoot = if (entry.kind == DriveLedgerKinds.NOTE_ATTACHMENT) {
            downloadsRoot
        } else {
            val inFolder = '/' in relative
            com.fileapex.platform.DownloadsPaths.landingFolder(safeFileName, downloadsRoot, insideFolder = inFolder)
        }
        val preferred = "${destRoot.trimEnd('/', '\\')}/${relative.trimStart('/', '\\')}"
        val preferredPath = Path(preferred).takeIf { com.fileapex.util.PathUtils.isConfinedOnDisk(preferred, destRoot) } ?: return RetrieveResult.FAILED
        val existingSize = SystemFileSystem.metadataOrNull(preferredPath)?.size
        val finalSize = entry.encryption?.plainSizeBytes ?: entry.sizeBytes
        if (SystemFileSystem.exists(preferredPath) &&
            finalSize > 0L &&
            existingSize == finalSize
        ) {
            driveLog("retrieve already on disk ${entry.fileName} bytes=$existingSize")
            bindRetrievedNote(entry, preferred)
            return RetrieveResult.OK
        }
        val destPath = if (SystemFileSystem.exists(preferredPath)) {
            UniqueFileNames.resolve(preferred)
        } else {
            preferred
        }
        val partPath = "$destPath.part"
        driveLog("retrieve ${entry.fileName} bytes=${entry.sizeBytes} dest=$destPath")
        val spaceVerdict = DriveRelaySpace.checkReceive(
            plainBytes = finalSize,
            storedBytes = entry.sizeBytes,
            encrypted = entry.encryption != null,
            freeBytes = freeBytesAt(File(destPath)),
            alreadyOnDiskBytes = SystemFileSystem.metadataOrNull(Path(partPath))?.size ?: 0L
        )
        DriveRelaySpace.explain(spaceVerdict)?.let { reason ->
            driveLog("retrieve blocked for space ${entry.fileName}")
            DriveRelayNotifier.notifyReceiveBlocked(entry.fileName, reason)
            return RetrieveResult.NO_SPACE
        }
        when (downloadWithProgress(entry, partPath)) {
            DownloadOutcome.DONE -> Unit
            DownloadOutcome.CANCELLED -> {
                cancellableCatching("removing a partial download") { SystemFileSystem.delete(Path(partPath), mustExist = false) }
                driveLog("retrieve cancelled by user ${entry.fileName}; kept on Drive")
                return RetrieveResult.CANCELLED
            }
            DownloadOutcome.CANCELLED_REMOVE -> {
                cancellableCatching("removing a partial download") { SystemFileSystem.delete(Path(partPath), mustExist = false) }
                withContext(NonCancellable) {
                    cancellableCatching("deleting a relayed file from Drive") { GoogleDriveClient.deleteFile(entry.driveFileId) }
                }
                driveLog("retrieve cancelled by user ${entry.fileName}; removed from Drive")
                return RetrieveResult.GONE
            }
        }
        val part = Path(partPath)
        if (!SystemFileSystem.exists(part)) return RetrieveResult.FAILED
        val have = SystemFileSystem.metadataOrNull(part)?.size
        if (entry.sizeBytes > 0L && have != null && have != entry.sizeBytes) {
            driveLog("retrieve incomplete have=$have expected=${entry.sizeBytes}")
            return RetrieveResult.FAILED
        }
        val dest = Path(destPath)
        val readyPart = entry.encryption?.let { encryption ->
            val plainPath = "$destPath.dec.part"
            val decrypted = decryptReceived(entry, encryption, partPath, plainPath)
            cancellableCatching("removing a partial download") { SystemFileSystem.delete(part, mustExist = false) }
            if (!decrypted) {
                cancellableCatching("removing a partial download") { SystemFileSystem.delete(Path(plainPath), mustExist = false) }
                return RetrieveResult.FAILED
            }
            Path(plainPath)
        } ?: part
        if (SystemFileSystem.exists(dest)) {
            SystemFileSystem.delete(dest)
        }
        SystemFileSystem.atomicMove(readyPart, dest)
        com.fileapex.network.SocketFileStreamer.keepDate(File(destPath), entry.modifiedEpochMs)
        bindRetrievedNote(entry, destPath)
        return if (SystemFileSystem.exists(Path(destPath))) RetrieveResult.OK else RetrieveResult.FAILED
    }

    private suspend fun bindRetrievedNote(entry: DriveLedgerEntry, destPath: String) {
        if (entry.kind != DriveLedgerKinds.NOTE_ATTACHMENT) return
        if (FileApexServices.noteRepository.isRetracted(null, entry.driveFileId, entry.contentHash)) return
        val bound = FileApexServices.noteRepository.bindDownloadedAttachment(
            noteId = entry.noteId,
            driveFileId = entry.driveFileId,
            checksum = entry.contentHash,
            localPath = destPath,
            fileName = entry.fileName,
            sizeBytes = entry.sizeBytes,
            pinned = entry.pinned
        )
        if (bound) return
        val noteId = entry.noteId.takeIf { it.isNotBlank() } ?: ("note-drive-" + entry.entryId)
        val already = FileApexServices.noteRepository.containsNoteOrChecksum(noteId, entry.contentHash)
        if (already) return
        FileApexServices.noteRepository.addNote(
            NoteRecord(
                noteId = noteId,
                sourceDeviceId = entry.sourceDeviceId,
                sourceDeviceName = "Paired Device",
                content = "",
                driveFileId = entry.driveFileId,
                checksum = entry.contentHash,
                epochMs = entry.uploadedAtEpochMs,
                isMine = false,
                attachmentFileName = entry.fileName,
                attachmentSizeBytes = entry.sizeBytes,
                attachmentPinned = entry.pinned,
                attachmentLocalPath = destPath
            )
        )
    }

    suspend fun materializeNoteAttachment(note: NoteRecord): String? {
        val driveId = note.driveFileId?.takeIf { it.isNotBlank() } ?: return null
        if (!GoogleDriveAuth.hasGrant()) return null
        val destRoot = defaultDownloadsDir()
        val rawName = note.attachmentFileName?.let { com.fileapex.util.PathUtils.safeFileName(it) } ?: "attachment"
        val name = com.fileapex.platform.storableEntryName(rawName, destRoot)
        val preferred = "${destRoot.trimEnd('/', '\\')}/$name"
        val existing = Path(preferred)
        if (SystemFileSystem.exists(existing)) {
            val size = SystemFileSystem.metadataOrNull(existing)?.size
            if (note.attachmentSizeBytes <= 0L || size == note.attachmentSizeBytes) {
                FileApexServices.noteRepository.setAttachmentLocalPath(note.noteId, preferred)
                return preferred
            }
        }
        val destPath = if (SystemFileSystem.exists(existing)) {
            UniqueFileNames.resolve(preferred)
        } else {
            preferred
        }
        driveLog("note attachment download name=$name dest=$destPath")
        GoogleDriveClient.downloadToPath(driveId, destPath, note.attachmentSizeBytes)
        FileApexServices.noteRepository.setAttachmentLocalPath(note.noteId, destPath)
        return destPath
    }

    internal suspend fun appendLedger(entry: DriveLedgerEntry) {
        mutex.withLock {
            mutateLedger { DriveLedgerCodec.upsert(it, entry) }
        }
    }

    private suspend fun mutateLedger(transform: (DriveLedger) -> DriveLedger) {
        var attempt = 0
        while (attempt < 4) {
            val snapshot = GoogleDriveClient.loadLedger()
            val next = transform(snapshot.ledger)
            val result = cancellableCatching("DriveRelayCoordinator: GoogleDriveClient.saveLedger") { GoogleDriveClient.saveLedger(next, snapshot.etag) }
            if (result.isSuccess) {
                val saved = result.getOrThrow()
                cachedLedger = saved.ledger
                cachedEtag = saved.etag
                return
            }
            val error = result.exceptionOrNull()
            if (error is DriveHttpException && error.status == 412) {
                cachedLedger = null
                cachedEtag = null
                attempt += 1
                continue
            }
            throw error ?: error("Ledger save failed")
        }
        error("Ledger save failed after retries")
    }

    private suspend fun deviceNamesForIds(deviceIds: List<String>): List<String> =
        deviceIds.map { id ->
            FileApexServices.deviceRepository.getDevice(id)?.deviceName ?: id
        }

    internal fun uniqueRemoteName(displayName: String): String {
        val safe = displayName.replace('/', '_').replace('\\', '_')
        return "${TimeUtils.now()}-${generateDeviceId().take(8)}-$safe"
    }
}

private enum class RetrieveResult {
    OK,
    FAILED,
    GONE,
    CANCELLED,
    NO_SPACE
}

/** Free bytes on the volume that holds [target], found from its nearest existing parent; null when it cannot be read. */
internal fun freeBytesAt(target: File): Long? {
    var dir: File? = target.absoluteFile.parentFile
    while (dir != null && !dir.exists()) dir = dir.parentFile
    return dir?.usableSpace?.takeIf { it > 0L }
}
