package com.fileapex.cloud.drive

import com.fileapex.cloud.FcmWakeCoordinator
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.domain.transfer.TransferOwner
import com.fileapex.i18n.AppI18n
import com.fileapex.io.*
import com.fileapex.platform.driveRelayOutboxDirectory
import com.fileapex.platform.generateDeviceId
import com.fileapex.platform.withLocalFile
import com.fileapex.security.useAndWipe
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** The send side of the Drive relay: the upload journal, space checks, sealing, resumable uploads and ledger entries for what was sent. */
object DriveRelaySender {
    internal val uploads by lazy {
        DriveUploadJournal(
            read = { FileApexServices.settings.driveRelay.pendingUploadsText() },
            write = { FileApexServices.settings.driveRelay.setPendingUploadsText(it) },
            outboxDir = File(driveRelayOutboxDirectory())
        )
    }

    /** Drops journal jobs that aged out and outbox copies no job owns. */
    internal fun housekeeping() {
        uploads.purgeExpired()
        uploads.sweepOrphans()
    }

    /** Why a relay send of these files cannot go, in words for the user, or null when it can. */
    suspend fun relayRefusal(sources: List<MultiCopySource>, targetDeviceIds: List<String>): String? {
        val driveSources = sources.map(::uploadSource)
        val resuming = uploads.find(uploads.fingerprint(driveSources, targetDeviceIds)) != null
        return refusalFor(sources.map { it.sizeBytes }, DriveRelayPolicy.encryptionEnabled(), copiesAlreadyHeld = resuming)
    }

    private suspend fun refusalFor(plainSizes: List<Long>, encrypt: Boolean, copiesAlreadyHeld: Boolean): String? {
        if (DriveRelayPolicy.payloadExceedsRelayLimit(plainSizes)) return DriveRelayPolicy.relayLimitExceededMessage(plainSizes)
        val driveFree = cancellableCatching { GoogleDriveClient.storageFreeBytes() }
            .onFailure { error ->
                if (error is CancellationException) throw error
                driveLogError("Drive free space unknown, sending anyway", error)
            }
            .getOrNull()
        val senderFree = if (encrypt && !copiesAlreadyHeld) freeBytesAt(File(driveRelayOutboxDirectory(), "x")) else null
        return DriveRelaySpace.explain(DriveRelaySpace.checkSend(plainSizes, encrypt, driveFree, senderFree))
    }

    private fun uploadSource(source: MultiCopySource) =
        DriveUploadSource.of(source.absolutePath, source.sizeBytes)

    /** The queue row for these files is gone (delivered, removed or aged out), so a half-finished relay send is not needed. */
    fun discardUploadsFor(absolutePaths: List<String>) {
        cancellableCatching("dropping a pending Drive upload") { uploads.discardForPaths(absolutePaths) }
            .onFailure { error -> if (error is CancellationException) throw error }
    }

    fun discardAllUploads() {
        cancellableCatching("dropping pending Drive uploads") { uploads.discardAll() }
            .onFailure { error -> if (error is CancellationException) throw error }
    }

    suspend fun uploadNoteAttachment(
        localPath: String,
        displayName: String,
        noteId: String = ""
    ): DriveLedgerEntry {
        require(DriveRelayPolicy.canSend()) { "Cellular Google Drive Relay is not enabled" }
        val fileLen = SystemFileSystem.metadataOrNull(Path(localPath))?.size
            ?: error("Attachment file not found")
        refusalFor(listOf(fileLen), encrypt = false, copiesAlreadyHeld = false)?.let { throw IllegalArgumentException(it) }
        val uploaded = GoogleDriveClient.uploadResumable(localPath, DriveRelayCoordinator.uniqueRemoteName(displayName))
        val selfId = loadLocalIdentity().deviceId
        val entry = DriveLedgerEntry(
            entryId = generateDeviceId(),
            uploadedAtEpochMs = TimeUtils.now(),
            sourceDeviceId = selfId,
            driveFileId = uploaded.id,
            contentHash = uploaded.contentHash,
            fileName = displayName,
            sizeBytes = uploaded.sizeBytes,
            targetScope = DriveLedgerScope.BROADCAST,
            kind = DriveLedgerKinds.NOTE_ATTACHMENT,
            retrievedBy = listOf(selfId),
            delivery = listOf(
                DriveTargetStatus(selfId, DriveDeliveryStates.RETRIEVED, TimeUtils.now())
            ),
            pinned = false,
            relativeDestPath = displayName,
            noteId = noteId
        )
        DriveRelayCoordinator.appendLedger(entry)
        FcmWakeCoordinator.dispatchDriveRelayPointer(entry.entryId)
        return entry
    }

    suspend fun uploadDirectTransfers(
        sources: List<MultiCopySource>,
        targetDeviceIds: List<String>
    ): List<DriveLedgerEntry> {
        require(DriveRelayPolicy.canSend()) { AppI18n.t("drive_relay_not_enabled") }
        require(sources.isNotEmpty()) { AppI18n.t("nothing_to_send_drive_relay") }
        sources.forEach { require(it.absolutePath.isNotBlank()) { "Drive relay source path is missing for ${it.fileName}" } }
        relayRefusal(sources, targetDeviceIds)?.let { throw IllegalArgumentException(it) }
        val selfId = loadLocalIdentity().deviceId
        val encrypt = DriveRelayPolicy.encryptionEnabled()
        // Fail closed: with encryption on, a target that has no key yet must not get a plaintext copy.
        val targetKeys = if (encrypt) {
            targetDeviceIds.associateWith { id ->
                val peer = FileApexServices.deviceRepository.getDevice(id)
                peer?.publicKey?.takeIf { it.isNotBlank() }
                    ?: error("Drive encryption is on but ${peer?.deviceName ?: id} has no encryption key")
            }
        } else {
            emptyMap()
        }
        val driveSources = sources.map(::uploadSource)
        val fingerprint = uploads.fingerprint(driveSources, targetDeviceIds)
        val job = uploads.find(fingerprint) ?: uploads.open(
            fingerprint,
            driveSources,
            targetDeviceIds,
            sources.map {
                DriveUploadFile(
                    fileName = it.fileName,
                    relativeDestPath = it.relativeDestPath.ifBlank { it.fileName },
                    sourcePath = it.absolutePath,
                    encrypted = encrypt
                )
            }
        )
        val totalBytes = sources.sumOf { it.sizeBytes }
        val created = mutableListOf<DriveLedgerEntry>()
        val handle = Job(currentCoroutineContext()[Job])
        TransferActivityGuard.beginTransfer(fileName = sources.first().fileName)
        TransferActivityGuard.beginDriveRelay()
        val unregister = TransferActivityGuard.registerCancelable(
            handle,
            currentCoroutineContext()[TransferOwner]?.id.orEmpty()
        )
        try {
            withContext(handle) {
                var finishedBytes = 0L
                for (index in sources.indices) {
                    finishedBytes += withLocalFile(sources[index].absolutePath) {
                        relayOneFile(job, index, sources[index], selfId, targetDeviceIds, targetKeys, finishedBytes, totalBytes, created)
                    }
                }
            }
            uploads.finish(job.jobId)
        } catch (error: CancellationException) {
            if (handle.isCancelled && currentCoroutineContext().isActive) {
                uploads.discard(job.jobId)
                if (TransferActivityGuard.removeFromDriveRequested()) {
                    withContext(NonCancellable) { removeUploadedEntries(created) }
                }
            }
            throw error
        } catch (error: DriveHttpException) {
            if (DriveResumableSession.isFatalStatus(error.status)) uploads.discard(job.jobId)
            throw error
        } finally {
            unregister()
            handle.complete()
            TransferActivityGuard.endDriveRelay()
            TransferActivityGuard.endTransfer()
        }
        if (created.isEmpty()) {
            error("Drive relay did not upload any files")
        }
        FcmWakeCoordinator.dispatchDriveRelayPointer(
            entryId = created.first().entryId,
            targetDeviceIds = targetDeviceIds
        )
        return created
    }

    /** Takes one file of a job as far as it can go, from wherever an earlier try stopped. Returns the bytes it counts toward progress. */
    private suspend fun relayOneFile(
        job: DriveUploadJob,
        index: Int,
        source: MultiCopySource,
        selfId: String,
        targetDeviceIds: List<String>,
        targetKeys: Map<String, String>,
        finishedBytes: Long,
        totalBytes: Long,
        created: MutableList<DriveLedgerEntry>
    ): Long {
        var file = uploads.find(job.fingerprint)?.files?.get(index) ?: error("Drive upload job is gone")
        if (file.driveFileId == null) {
            if (!file.encrypted) {
                if (file.remoteName.isBlank()) {
                    uploads.updateFile(job.jobId, index) {
                        it.copy(uploadPath = source.absolutePath, uploadSizeBytes = source.sizeBytes, remoteName = DriveRelayCoordinator.uniqueRemoteName(source.fileName))
                    }
                }
            } else if (!DriveUploadJournal.copyIsUsable(file) || hasOlderLock(file)) {
                sealIntoOutbox(job, index, source, selfId, targetKeys)
            }
            file = uploads.find(job.fingerprint)?.files?.get(index) ?: error("Drive upload job is gone")
            driveLog("upload start index=$index resume=${file.sessionUrl != null}")
            val uploaded = GoogleDriveClient.uploadResumable(
                file.uploadPath,
                file.remoteName,
                existingSessionUrl = file.sessionUrl,
                onSessionStarted = { url -> uploads.updateFile(job.jobId, index) { it.copy(sessionUrl = url) } },
                onProgress = { sent, _ ->
                    if (totalBytes > 0L) TransferActivityGuard.updateProgress(finishedBytes + sent, totalBytes)
                }
            )
            uploads.updateFile(job.jobId, index) {
                it.copy(driveFileId = uploaded.id, contentHash = uploaded.contentHash, uploadSizeBytes = uploaded.sizeBytes, sessionUrl = null)
            }
            if (file.encrypted) File(file.uploadPath).delete()
            driveLog("upload ok id=${uploaded.id} bytes=${uploaded.sizeBytes}")
            file = uploads.find(job.fingerprint)?.files?.get(index) ?: error("Drive upload job is gone")
        }
        val driveFileId = checkNotNull(file.driveFileId)
        if (file.entryIds.isEmpty()) {
            val ids = targetDeviceIds.associateWith { generateDeviceId() }
            val at = TimeUtils.now()
            uploads.updateFile(job.jobId, index) { it.copy(entryIds = ids, entriesAtEpochMs = at) }
            file = uploads.find(job.fingerprint)?.files?.get(index) ?: error("Drive upload job is gone")
        }
        val entries = targetDeviceIds.map { targetId ->
            DriveLedgerEntry(
                entryId = file.entryIds.getValue(targetId),
                uploadedAtEpochMs = file.entriesAtEpochMs,
                sourceDeviceId = selfId,
                driveFileId = driveFileId,
                contentHash = file.contentHash,
                fileName = file.fileName,
                sizeBytes = file.uploadSizeBytes,
                targetScope = targetId,
                kind = DriveLedgerKinds.FILE_TRANSFER,
                retrievedBy = emptyList(),
                delivery = listOf(
                    DriveTargetStatus(targetId, DriveDeliveryStates.PENDING_SYNC, file.entriesAtEpochMs)
                ),
                pinned = false,
                relativeDestPath = file.relativeDestPath,
                encryption = file.encryption,
                modifiedEpochMs = File(source.absolutePath).lastModified()
            )
        }
        if (!file.ledgerAppended) {
            entries.forEach { DriveRelayCoordinator.appendLedger(it) }
            uploads.updateFile(job.jobId, index) { it.copy(ledgerAppended = true) }
        }
        created += entries
        return file.uploadSizeBytes
    }

    /** The copy was sealed before a target agreed on a pair secret: its file key is in the older lock, so the copy is made again. */
    private suspend fun hasOlderLock(file: DriveUploadFile): Boolean =
        file.encryption?.let { FileApexServices.pairSecrets?.hasOlderLock(it.wrappedKeys) } == true

    /** Seals the source into the outbox under a fresh key, written as `.part` and renamed so a half copy is never used. */
    private suspend fun sealIntoOutbox(
        job: DriveUploadJob,
        index: Int,
        source: MultiCopySource,
        selfId: String,
        targetKeys: Map<String, String>
    ) {
        val finalCopy = uploads.outboxFile(job.jobId, index)
        val partCopy = File(finalCopy.path + ".part")
        finalCopy.parentFile?.mkdirs()
        val currentJob = currentCoroutineContext()[Job]
        val encryption = DriveRelayCrypto.newKey().useAndWipe { fileKey ->
            val sealed = withContext(Dispatchers.IO) {
                DriveRelayCrypto.encryptFile(File(source.absolutePath), partCopy, fileKey) { currentJob?.ensureActive() }
            }
            DriveEntryEncryption(
                plainSizeBytes = sealed.plainSizeBytes,
                plainSha256 = sealed.plainSha256,
                wrappedKeys = targetKeys.mapValues { (id, publicKey) -> ClipboardE2ee.encrypt(fileKey, selfId, id, publicKey) }
            )
        }
        moveFile(partCopy, finalCopy, replaceExisting = true, atomic = true)
        uploads.updateFile(job.jobId, index) {
            it.copy(
                uploadPath = finalCopy.absolutePath,
                uploadSizeBytes = finalCopy.length(),
                remoteName = "${TimeUtils.now()}-${generateDeviceId().take(8)}.fxe",
                sessionUrl = null,
                encryption = encryption
            )
        }
    }

    /** "Cancel and remove from Drive": deletes what a cancelled send already put on Drive. */
    private suspend fun removeUploadedEntries(entries: List<DriveLedgerEntry>) {
        if (entries.isEmpty()) return
        val entryIds = entries.map { it.entryId }.toSet()
        entries.map { it.driveFileId }.distinct().forEach { driveFileId ->
            cancellableCatching("deleting a relayed file from Drive") { GoogleDriveClient.deleteFile(driveFileId) }
        }
        cancellableCatching("DriveRelaySender: dropping ledger entries") { DriveRelayCoordinator.dropLedgerEntries(entryIds) }
        driveLog("removed ${entries.size} cancelled relay entr(ies) from Drive")
    }
}
