package com.fileapex.domain.share

import com.fileapex.data.bulletin.BulletinFileContent
import com.fileapex.data.bulletin.isBlankRow
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.domain.transfer.QueuedTransferSources
import com.fileapex.domain.transfer.ShareStagingCleanup
import com.fileapex.io.*
import kotlinx.coroutines.flow.first

/**
 * Copies made for a share whose app gave no readable file path. A Bulletin Board post serves its copy and a queued send
 * reads it later, so a copy goes only when neither needs it. Original files are never touched.
 */
class StagedShareFiles(database: FileApexDatabase, private val arrivedAt: (File) -> Long = File::arrivedAt) {
    private val messageDao = database.messageDao()
    private val queueDao = database.pendingTransferDao()

    /** Removes the copies among [paths] that nothing needs any more. */
    suspend fun release(paths: Collection<String>) {
        if (paths.none { ShareStagingCleanup.sessionRootForFile(it) != null }) return
        ShareStagingCleanup.deleteUnused(paths, neededPaths() ?: return)
    }

    /** Removes copies left behind, for example by a post another device deleted. A share may still be on screen, so recent ones stay. */
    suspend fun sweep(stagingRoot: String, nowMs: Long) {
        val old = File(stagingRoot).listFiles().orEmpty().filter { it.isDirectory }.flatMap { session ->
            session.listFiles().orEmpty().filter { nowMs - arrivedAt(it) > ABANDONED_AFTER_MS }
        }
        if (old.isNotEmpty()) release(old.map { it.path })
    }

    /** Null when a post or a queued send cannot be read right now: then every copy might be needed. */
    private suspend fun neededPaths(): Set<String>? {
        val needed = mutableSetOf<String>()
        for (message in messageDao.getActiveOnce()) {
            if (message.isBlankRow()) return null
            if (!BulletinFileContent.isFile(message.contentType)) continue
            val meta = BulletinFileContent.decode(message.content) ?: return null
            meta.localPath?.takeIf { it.isNotBlank() }?.let { needed += it }
        }
        for (entity in queueDao.observeAll().first()) {
            val paths = QueuedTransferSources.absolutePathsFromEntity(entity)
            if (paths.isEmpty()) return null
            needed += paths
        }
        return needed
    }

    private companion object {
        const val ABANDONED_AFTER_MS = 24L * 60 * 60 * 1000
    }
}
