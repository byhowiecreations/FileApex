package com.fileapex.data.bulletin

import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.note.NoteChecklistItem
import com.fileapex.data.note.NoteRecord
import com.fileapex.domain.share.StagedShareFiles
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.PhotosAssets
import com.fileapex.platform.shareStagingDirectory
import com.fileapex.update.BulletinApkUpdatePolicy
import com.fileapex.util.cancellableCatching
import com.fileapex.util.sha256HexFile
import com.fileapex.util.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.encodeToString

class BulletinBoardRepository(
    private val database: FileApexDatabase
) {
    private val json = BulletinFileContent.json

    private val pendingRetractByKind = mutableMapOf<String, BulletinRetractByKindPayload>()

    private val messageDao = database.messageDao()
    private val tombstoneDao = database.tombstoneDao()
    private val flagDao = database.messageFlagDao()
    private val checklistDao = database.checklistItemDao()
    private val outboxDao = database.outboxDao()
    private val transactionDao = database.transactionDao()
    private val stagedFiles = StagedShareFiles(database)

    val messages: Flow<List<MessageEntity>> = messageDao.observeActive()

    fun observeAsNotes(): Flow<List<NoteRecord>> = combine(messages, checklistDao.observeActive()) { rows, items ->
        val byList = items.groupBy { it.messageId }
        rows.map { row ->
            val note = row.toNoteRecord()
            if (row.contentType != BulletinContentType.CHECKLIST) note
            else note.copy(checklist = byList[row.id].orEmpty().map { NoteChecklistItem(it.itemId, it.text, it.done) })
        }
    }

    suspend fun getMessage(id: String): MessageEntity? = messageDao.getById(id)

    suspend fun ingestLocalBatteryAlert(levelPercent: Int?): MessageEntity {
        val identity = loadLocalIdentity()
        val selfName = LocalDeviceNameStore.current().ifBlank { identity.deviceName }
        val message = MessageEntity(
            id = "msg-" + TimeUtils.now() + "-" + (1000..9999).random(),
            originDeviceId = identity.deviceId,
            senderName = selfName,
            content = BulletinMessageKind.batteryAlertContent(levelPercent),
            contentType = BulletinContentType.BATTERY_LOW,
            timestamp = TimeUtils.now(),
            isDeleted = false,
            isPinned = false
        )
        messageDao.upsert(message.copy(updatedAt = BulletinStampClock.next()))
        return message
    }

    suspend fun applyRetractByKind(
        originDeviceId: String,
        contentType: Int,
        deletedAt: Long
    ): List<String> {
        val id = originDeviceId.trim()
        if (id.isEmpty()) return emptyList()
        val targets = messageDao.getActiveOnce().filter { message ->
            message.originDeviceId == id &&
                BulletinMessageKind.matchesRetract(message.contentType, message.content, contentType)
        }
        if (targets.isEmpty()) return emptyList()
        for (message in targets) {
            transactionDao.applyTombstone(
                TombstoneEntity(
                    id = message.id,
                    deletedAt = deletedAt,
                    originDeviceId = id
                )
            )
        }
        return targets.map { it.id }
    }

    fun rememberRetractByKind(payload: BulletinRetractByKindPayload) {
        val payloadId = BulletinMessageKind.retractPayloadId(payload.originDeviceId, payload.contentType)
        pendingRetractByKind[payloadId] = payload
    }

    fun pendingRetractByKind(payloadId: String): BulletinRetractByKindPayload? =
        pendingRetractByKind[payloadId]

    suspend fun isTombstoned(id: String): Boolean = tombstoneDao.countById(id) > 0

    suspend fun ingestLocalText(content: String, link: Boolean = false, assignedId: String? = null, senderName: String? = null): MessageEntity {
        val identity = loadLocalIdentity()
        val selfName = LocalDeviceNameStore.current().ifBlank { identity.deviceName }
        val trimmed = content.trim()
        val message = MessageEntity(
            id = assignedId ?: ("msg-" + TimeUtils.now() + "-" + (1000..9999).random()),
            originDeviceId = identity.deviceId,
            senderName = senderName ?: selfName,
            content = trimmed,
            contentType = if (link) BulletinContentType.LINK else BulletinContentType.TEXT,
            timestamp = TimeUtils.now(),
            isDeleted = false,
            isPinned = false
        )
        messageDao.upsert(message.copy(updatedAt = BulletinStampClock.next()))
        return message
    }

    /** A new checklist post with its first lines; returns what must be sent to the other devices. */
    suspend fun ingestLocalChecklist(title: String, lines: List<String>): Pair<MessageEntity, List<ChecklistItemEntity>> = withContext(Dispatchers.IO) {
        val identity = loadLocalIdentity()
        val now = TimeUtils.now()
        val message = MessageEntity(
            id = "msg-" + now + "-" + (1000..9999).random(),
            originDeviceId = identity.deviceId,
            senderName = LocalDeviceNameStore.current().ifBlank { identity.deviceName },
            content = title.trim(),
            contentType = BulletinContentType.CHECKLIST,
            timestamp = now
        )
        messageDao.upsert(message.copy(updatedAt = BulletinStampClock.next()))
        val items = lines.map(BulletinChecklist::cleanText).filter { it.isNotEmpty() }.take(BulletinChecklist.MAX_ITEMS)
            .mapIndexed { index, text -> newChecklistItem(message.id, text, now + index, identity.deviceId) }
        items.forEach { transactionDao.applyChecklistItem(it, BulletinStampClock.next()) }
        message to items
    }

    suspend fun addChecklistItem(messageId: String, text: String): ChecklistItemEntity? = withContext(Dispatchers.IO) {
        val clean = BulletinChecklist.cleanText(text)
        if (clean.isEmpty() || checklistDao.countActive(messageId) >= BulletinChecklist.MAX_ITEMS) return@withContext null
        val item = newChecklistItem(messageId, clean, TimeUtils.now(), loadLocalIdentity().deviceId)
        transactionDao.applyChecklistItem(item, BulletinStampClock.next())
        item
    }

    suspend fun setChecklistItemDone(itemId: String, done: Boolean): ChecklistItemEntity? =
        changeChecklistItem(itemId) { it.copy(done = done) }

    suspend fun removeChecklistItem(itemId: String): ChecklistItemEntity? =
        changeChecklistItem(itemId) { it.copy(deleted = true) }

    private suspend fun changeChecklistItem(itemId: String, change: (ChecklistItemEntity) -> ChecklistItemEntity): ChecklistItemEntity? =
        withContext(Dispatchers.IO) {
            val existing = checklistDao.get(itemId) ?: return@withContext null
            val changed = BulletinChecklist.localChange(existing, change(existing), loadLocalIdentity().deviceId, TimeUtils.now())
            transactionDao.applyChecklistItem(changed, BulletinStampClock.next())
            changed
        }

    private fun newChecklistItem(messageId: String, text: String, position: Long, setBy: String) = ChecklistItemEntity(
        itemId = "item-" + position + "-" + (1000..9999).random(),
        messageId = messageId, text = text, done = false, deleted = false,
        position = position, stamp = BulletinStampClock.next(), setBy = setBy
    )

    /**
     * Posts the owner's files: one as a plain post, several as one set. Every file is read before the first is stored, so
     * a file that cannot be read means nothing is posted. An app update stays a post of its own, because the other
     * devices install it from that post.
     */
    suspend fun ingestLocalFiles(
        files: List<BulletinPostFile>,
        caption: String = "",
        messageId: String? = null
    ): List<MessageEntity> = withContext(Dispatchers.IO) {
        val chosen = files.distinctBy { it.path }
        check(chosen.isNotEmpty()) { AppI18n.t("nothing_to_post_bulletin") }
        check(chosen.size <= BulletinFileSets.MAX_FILES) { AppI18n.t("bulletin_too_many_files", BulletinFileSets.MAX_FILES.toString()) }
        val identity = loadLocalIdentity()
        val selfName = LocalDeviceNameStore.current().ifBlank { identity.deviceName }
        val now = TimeUtils.now()
        val baseId = messageId ?: ("msg-" + now + "-" + (1000..9999).random())
        val (updates, ordinary) = chosen.partition { BulletinApkUpdatePolicy.isReleaseApk(it.fileName) }
        val setSize = ordinary.size.takeIf { it > 1 }
        val posts = (ordinary + updates).mapIndexed { position, file ->
            val meta = ownFileMetadata(file, identity.deviceId)
            val inSet = setSize != null && position < setSize
            val content = json.encodeToString(if (inSet) meta.copy(setId = baseId, setIndex = position, setCount = setSize) else meta)
            MessageEntity(
                id = if (chosen.size == 1) baseId else BulletinFileSets.memberId(baseId, position),
                originDeviceId = identity.deviceId,
                senderName = selfName,
                content = if (position == 0 && caption.isNotBlank()) "$caption\n$content" else content,
                contentType = if (meta.previewBase64 != null) BulletinContentType.IMAGE_PREVIEW else BulletinContentType.FILE_METADATA,
                // A version without sets lists them by time, so they keep their order there.
                timestamp = now + position
            )
        }
        transactionDao.storeOwnPosts(posts)
        posts
    }

    /** An iPhone Photos item keeps its library id and streams from the library whenever a peer asks. */
    private suspend fun ownFileMetadata(file: BulletinPostFile, selfId: String): BulletinFileMetadata {
        PhotosAssets.at(file.path)?.let { return BulletinPhotosItem.metadata(it, selfId) }
        val onDisk = SystemFileSystem.metadataOrNull(Path(file.path))
        check(onDisk?.isRegularFile == true) { AppI18n.t("bulletin_file_unreadable", file.fileName) }
        return BulletinFileMetadata(
            fileName = file.fileName,
            sizeBytes = onDisk.size,
            sha256 = sha256HexFile(file.path),
            originNode = selfId,
            localPath = file.path,
            previewBase64 = cancellableCatching("BulletinBoardRepository ownFileMetadata") {
                BulletinMediaHelper.buildImagePreviewBase64(file.path)
            }.getOrNull()
        )
    }

    /** The posts to delete with [id]: its whole set, files that have not arrived here included. */
    suspend fun fileSetIds(id: String): List<String> = BulletinFileSets.idsToDelete(id, messageDao.getActiveOnce())

    /** The posts here that share a row with [id]. */
    suspend fun fileSetMembers(id: String): List<MessageEntity> = BulletinFileSets.membersOf(id, messageDao.getActiveOnce())

    suspend fun upsertFromSync(payload: BulletinMessagePayload): Boolean {
        if (tombstoneDao.countById(payload.id) > 0) return false
        val existing = messageDao.getById(payload.id)
        val locked = flagDao.get(BulletinFlags.id(payload.id, BulletinFlags.LOCKED))?.enabled ?: existing?.isPinned ?: false
        val incoming = MessageEntity(
            id = payload.id,
            originDeviceId = payload.originDeviceId,
            senderName = payload.senderName,
            content = stripMissingLocalPath(payload.content, payload.contentType),
            contentType = payload.contentType,
            timestamp = payload.timestamp,
            isDeleted = false,
            isPinned = locked
        )
        if (incoming.isBlankRow()) return false
        BulletinChange.messageToStore(existing, incoming, BulletinStampClock.next())?.let { messageDao.upsert(it) }
        return true
    }

    suspend fun applyTombstone(payload: BulletinTombstonePayload) {
        val servedPath = messageDao.getById(payload.id)?.takeIf { BulletinFileContent.isFile(it.contentType) }
            ?.let { decodeFileMetadata(it)?.localPath }
        transactionDao.applyTombstone(
            TombstoneEntity(
                id = payload.id,
                deletedAt = payload.deletedAt,
                originDeviceId = payload.originDeviceId,
                remotePurge = payload.remotePurge
            )
        )
        if (!servedPath.isNullOrBlank()) stagedFiles.release(listOf(servedPath))
    }

    suspend fun sweepStagedShares(nowMs: Long = TimeUtils.now()) {
        stagedFiles.sweep(shareStagingDirectory() ?: return, nowMs)
    }

    suspend fun deleteMessageLocalOnly(id: String) {
        val identity = loadLocalIdentity()
        applyTombstone(
            BulletinTombstonePayload(
                id = id,
                deletedAt = TimeUtils.now(),
                originDeviceId = identity.deviceId,
                remotePurge = false
            )
        )
    }

    suspend fun deleteMessage(id: String, remotePurge: Boolean = false) {
        val identity = loadLocalIdentity()
        applyTombstone(
            BulletinTombstonePayload(
                id = id,
                deletedAt = TimeUtils.now(),
                originDeviceId = identity.deviceId,
                remotePurge = remotePurge
            )
        )
    }

    /** Locks or unlocks a message for the whole cluster; returns the flag to send to the other devices. */
    suspend fun setPinned(id: String, pinned: Boolean): MessageFlagEntity = setFlag(id, BulletinFlags.LOCKED, pinned)

    /** Changes one of the cluster-wide marks of a post (locked, task, done); returns the flag to send to the other devices. */
    suspend fun setFlag(id: String, kind: String, enabled: Boolean): MessageFlagEntity = withContext(Dispatchers.IO) {
        val existing = flagDao.get(BulletinFlags.id(id, kind))
        val flag = BulletinFlags.localChange(existing, id, kind, enabled, loadLocalIdentity().deviceId, TimeUtils.now())
        transactionDao.applyFlag(flag, BulletinStampClock.next())
        flag
    }

    suspend fun enqueueOutboxForAllPeers(payloadType: Int, payloadIds: List<String>, peerIds: List<String>) {
        val selfId = loadLocalIdentity().deviceId
        val now = TimeUtils.now()
        val entries = peerIds.filter { it != selfId }.flatMap { peerId ->
            payloadIds.map { payloadId ->
                OutboxEntity(targetDeviceId = peerId, payloadType = payloadType, payloadId = payloadId, createdAt = now)
            }
        }
        if (entries.isNotEmpty()) {
            transactionDao.insertOutboxEntries(entries)
        }
    }

    suspend fun getOutboxForDevice(deviceId: String, limit: Int): List<OutboxEntity> =
        outboxDao.getForDevice(deviceId, limit)

    suspend fun removeOutboxEntry(outboxId: Long) = outboxDao.deleteById(outboxId)

    suspend fun pruneStaleOutbox(nowMs: Long = TimeUtils.now()): Int {
        val cutoff = nowMs - BulletinBoardPolicy.OUTBOX_TTL_MS
        return outboxDao.deleteOlderThan(cutoff)
    }

    suspend fun pruneOldMessages(nowMs: Long = TimeUtils.now()): Int {
        val cutoff = nowMs - BulletinBoardPolicy.RETENTION_HORIZON_MS
        return messageDao.pruneUnpinnedOlderThan(cutoff)
    }

    suspend fun bindLocalPath(messageId: String, localPath: String) {
        val existing = messageDao.getById(messageId) ?: return
        if (existing.contentType != BulletinContentType.FILE_METADATA &&
            existing.contentType != BulletinContentType.IMAGE_PREVIEW
        ) {
            return
        }
        val meta = cancellableCatching("BulletinBoardRepository bindLocalPath") {
            json.decodeFromString<BulletinFileMetadata>(extractMetadataJson(existing.content))
        }.getOrNull() ?: return
        val updated = meta.copy(localPath = localPath)
        messageDao.upsert(existing.copy(content = rebuildContent(existing.content, updated)))
    }

    fun decodeFileMetadata(message: MessageEntity): BulletinFileMetadata? {
        return cancellableCatching("BulletinBoardRepository decodeFileMetadata") {
            json.decodeFromString<BulletinFileMetadata>(extractMetadataJson(message.content))
        }.getOrNull()
    }

    /** A peer's file path or Photos id means nothing on this device and must never decide which local file is served. */
    fun stripRemoteLocalPath(content: String, contentType: Int): String {
        if (contentType != BulletinContentType.FILE_METADATA &&
            contentType != BulletinContentType.IMAGE_PREVIEW
        ) {
            return content
        }
        val meta = cancellableCatching("BulletinBoardRepository stripRemoteLocalPath") {
            json.decodeFromString<BulletinFileMetadata>(extractMetadataJson(content))
        }.getOrNull() ?: return content
        if (meta.localPath.isNullOrBlank() && meta.photosAssetId == null) return content
        return rebuildContent(content, meta.copy(localPath = null, photosAssetId = null))
    }

    fun stripMissingLocalPath(content: String, contentType: Int): String {
        if (contentType != BulletinContentType.FILE_METADATA &&
            contentType != BulletinContentType.IMAGE_PREVIEW
        ) {
            return content
        }
        val meta = cancellableCatching("BulletinBoardRepository stripMissingLocalPath") {
            json.decodeFromString<BulletinFileMetadata>(extractMetadataJson(content))
        }.getOrNull() ?: return content
        val stored = meta.localPath?.trim().orEmpty()
        val exists = stored.isNotEmpty() && cancellableCatching("BulletinBoardRepository stripMissingLocalPath 2") {
            kotlinx.io.files.SystemFileSystem.exists(kotlinx.io.files.Path(stored))
        }.getOrDefault(false)
        if ((exists || stored.isEmpty()) && meta.photosAssetId == null) return content
        // Content from elsewhere never names an item of this device's Photos library.
        return rebuildContent(content, meta.copy(localPath = stored.takeIf { exists }, photosAssetId = null))
    }

    private fun extractMetadataJson(content: String): String = BulletinFileContent.metadataJson(content)

    private fun rebuildContent(captionAndJson: String, meta: BulletinFileMetadata): String =
        BulletinFileContent.rebuild(captionAndJson, meta)
}
