package com.fileapex.cloud.drive

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.io.*
import com.fileapex.platform.PhotosAssets
import com.fileapex.security.crypto.Sha256Digest
import com.fileapex.util.TimeUtils
import com.fileapex.util.randomUuidString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class DriveUploadSource(val path: String, val sizeBytes: Long, val modifiedMs: Long) {
    companion object {
        /** A library item has a date only while its export is on disk, and its id already says which one it is. */
        fun of(path: String, sizeBytes: Long, isLibraryItem: (String) -> Boolean = { PhotosAssets.at(it) != null }) =
            DriveUploadSource(path, sizeBytes, if (isLibraryItem(path)) 0L else File(path).lastModified())
    }
}

/** One file of a relay send and how far it got: prepared copy, Drive session, uploaded id, ledger entries written. */
@Serializable
data class DriveUploadFile(
    val fileName: String,
    val relativeDestPath: String,
    val sourcePath: String,
    val encrypted: Boolean,
    val uploadPath: String = "",
    val uploadSizeBytes: Long = 0L,
    val remoteName: String = "",
    val sessionUrl: String? = null,
    val encryption: DriveEntryEncryption? = null,
    val driveFileId: String? = null,
    val contentHash: String = "",
    /** Ledger entry id per target, fixed before the first write so a retry writes the same entries. */
    val entryIds: Map<String, String> = emptyMap(),
    val entriesAtEpochMs: Long = 0L,
    val ledgerAppended: Boolean = false
)

@Serializable
data class DriveUploadJob(
    val jobId: String,
    val fingerprint: String,
    val createdAtEpochMs: Long,
    val targetDeviceIds: List<String>,
    val sources: List<DriveUploadSource>,
    val files: List<DriveUploadFile>
)

@Serializable
private data class JournalState(val jobs: List<DriveUploadJob> = emptyList())

/**
 * The one owner of relay sends that have not finished: which files, which Drive session, which encrypted copy in the outbox.
 * [read] and [write] hold the state as one text value (the sealed settings store); the outbox folder holds the copies.
 * A job with the same fingerprint (files, sizes, times, targets) resumes; any change to the files starts clean.
 */
class DriveUploadJournal(
    private val read: () -> String,
    private val write: (String) -> Unit,
    private val outboxDir: File,
    private val clock: () -> Long = { TimeUtils.now() }
) {
    private val lock = Lock()

    fun fingerprint(sources: List<DriveUploadSource>, targetDeviceIds: List<String>): String {
        val digest = Sha256Digest()
        sources.map { "${it.path}|${it.sizeBytes}|${it.modifiedMs}" }.sorted().forEach { digest.update("$it\n".encodeToByteArray()) }
        digest.update("#".encodeToByteArray())
        targetDeviceIds.sorted().forEach { digest.update("$it\n".encodeToByteArray()) }
        return digest.digest().toHexString()
    }

    fun find(fingerprint: String): DriveUploadJob? = lock.withLock { load().jobs.firstOrNull { it.fingerprint == fingerprint } }

    /** Starts a job; an earlier job over the same files (changed, or for other targets) and its copies are dropped first. */
    fun open(
        fingerprint: String,
        sources: List<DriveUploadSource>,
        targetDeviceIds: List<String>,
        files: List<DriveUploadFile>
    ): DriveUploadJob = lock.withLock {
        val paths = sources.map { it.path }.toSet()
        val state = load()
        val (replaced, kept) = state.jobs.partition { job -> job.sources.map { it.path }.toSet() == paths }
        replaced.forEach(::deleteCopies)
        val job = DriveUploadJob(randomUuidString(), fingerprint, clock(), targetDeviceIds, sources, files)
        save(JournalState(kept + job))
        job
    }

    fun updateFile(jobId: String, index: Int, transform: (DriveUploadFile) -> DriveUploadFile) = lock.withLock {
        val state = load()
        val jobs = state.jobs.map { job ->
            if (job.jobId != jobId) job else job.copy(files = job.files.mapIndexed { i, f -> if (i == index) transform(f) else f })
        }
        save(JournalState(jobs))
    }

    fun outboxFile(jobId: String, index: Int): File = File(outboxDir, "$jobId-$index.fxe")

    fun finish(jobId: String) = discard(jobId)

    fun discard(jobId: String) = lock.withLock {
        val state = load()
        state.jobs.filter { it.jobId == jobId }.forEach(::deleteCopies)
        save(JournalState(state.jobs.filterNot { it.jobId == jobId }))
    }

    fun discardForPaths(paths: List<String>) = lock.withLock {
        val wanted = paths.toSet()
        val state = load()
        val (dropped, kept) = state.jobs.partition { job -> job.sources.any { it.path in wanted } }
        dropped.forEach(::deleteCopies)
        if (dropped.isNotEmpty()) save(JournalState(kept))
    }

    fun discardAll() = lock.withLock {
        save(JournalState())
        outboxDir.listFiles()?.forEach { it.delete() }
        outboxDir.deleteIfExists()
    }

    fun purgeExpired() = lock.withLock {
        val now = clock()
        val state = load()
        val (expired, kept) = state.jobs.partition { now - it.createdAtEpochMs >= DriveRelayPolicy.PURGE_AFTER_MS }
        expired.forEach(::deleteCopies)
        if (expired.isNotEmpty()) save(JournalState(kept))
    }

    /** Run at launch, before any upload: removes copies and half-written copies that no job owns. */
    fun sweepOrphans() = lock.withLock {
        val owned = load().jobs.flatMap { job -> job.files.indices.map { outboxFile(job.jobId, it).name } }.toSet()
        outboxDir.listFiles()?.filter { it.name !in owned }?.forEach { it.delete() }
    }

    private fun deleteCopies(job: DriveUploadJob) {
        job.files.indices.forEach { index ->
            val copy = outboxFile(job.jobId, index)
            copy.delete()
            File(copy.path + ".part").delete()
        }
    }

    private fun load(): JournalState {
        val text = read()
        if (text.isBlank()) return JournalState()
        return try {
            json.decodeFromString<JournalState>(text)
        } catch (error: SerializationException) {
            driveLogError("upload journal unreadable, starting empty", error)
            JournalState()
        }
    }

    private fun save(state: JournalState) = write(if (state.jobs.isEmpty()) "" else json.encodeToString(state))

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun copyIsUsable(file: DriveUploadFile): Boolean {
            if (file.uploadPath.isBlank()) return false
            val copy = File(file.uploadPath)
            return copy.isFile && copy.length() == file.uploadSizeBytes
        }
    }
}
