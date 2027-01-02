package com.fileapex.domain.transfer

import com.fileapex.io.*
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.QueuedSourceSnapshot
import com.fileapex.data.db.QueuedTransferSourceKind
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.ExternalFolders
import com.fileapex.platform.PhotosAssetInfo
import com.fileapex.platform.PhotosAssets
import com.fileapex.platform.PhotosCachePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.fileapex.util.cancellableCatching

/** Reads and rewrites the source lists a queued transfer stores as JSON. */
internal object QueuedTransferSources {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun sourceSummaryFromEntity(entity: PendingTransferEntity): String =
        when (cancellableCatching("QueuedTransferSources: QueuedTransferSourceKind.valueOf") { QueuedTransferSourceKind.valueOf(entity.sourceKind) }.getOrNull()) {
            QueuedTransferSourceKind.LocalRoots -> {
                val paths = cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                    json.decodeFromString(ListSerializer(String.serializer()), entity.sourceJson)
                }.getOrDefault(emptyList())
                pathSummary(paths)
            }
            QueuedTransferSourceKind.Sources -> {
                val snapshots = cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                    json.decodeFromString(ListSerializer(QueuedSourceSnapshot.serializer()), entity.sourceJson)
                }.getOrDefault(emptyList())
                fileSummary(snapshots.map { it.toSource() })
            }
            null -> entity.displayLabel
        }

    fun decodeDeviceIds(jsonPayload: String): List<String> =
        cancellableCatching("QueuedTransferSources: json.decodeFromString") {
            json.decodeFromString(ListSerializer(String.serializer()), jsonPayload)
        }.getOrDefault(emptyList())

    fun decodeSources(
        entity: PendingTransferEntity,
        persistHealed: (PendingTransferEntity) -> Unit
    ): List<MultiCopySource>? =
        when (cancellableCatching("QueuedTransferSources: QueuedTransferSourceKind.valueOf") { QueuedTransferSourceKind.valueOf(entity.sourceKind) }.getOrNull()) {
            QueuedTransferSourceKind.LocalRoots -> {
                val paths = cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                    json.decodeFromString(ListSerializer(String.serializer()), entity.sourceJson)
                }.getOrNull() ?: return null
                val healed = paths.map { healPathIfMissing(it) }
                if (healed != paths) {
                    persistHealed(
                        entity.copy(
                            sourceJson = json.encodeToString(ListSerializer(String.serializer()), healed),
                            lastError = null
                        )
                    )
                }
                LocalTransferTree.expandAbsolutePaths(healed).map { it as MultiCopySource }
            }
            QueuedTransferSourceKind.Sources -> {
                val snapshots = cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                    json.decodeFromString(ListSerializer(QueuedSourceSnapshot.serializer()), entity.sourceJson)
                }.getOrNull() ?: return null
                val healed = snapshots.map { healSnapshotIfMissing(it) }
                if (healed != snapshots) {
                    persistHealed(
                        entity.copy(
                            sourceJson = json.encodeToString(ListSerializer(QueuedSourceSnapshot.serializer()), healed),
                            lastError = null
                        )
                    )
                }
                healed.map { it.toSource() }
            }
            null -> null
        }

    /**
     * Name of a queued local file that no longer matches what was queued (size or modified time), or null.
     * A Photos original cannot change under its library id, and its file is a copy made for the send, so its time says nothing.
     */
    fun changedSourceName(
        entity: PendingTransferEntity,
        isLibraryItem: (String) -> Boolean = { PhotosAssets.at(it) != null }
    ): String? {
        if (cancellableCatching("QueuedTransferSources: QueuedTransferSourceKind.valueOf") { QueuedTransferSourceKind.valueOf(entity.sourceKind) }.getOrNull() !=
            QueuedTransferSourceKind.Sources
        ) {
            return null
        }
        val snapshots = cancellableCatching("QueuedTransferSources: json.decodeFromString") {
            json.decodeFromString(ListSerializer(QueuedSourceSnapshot.serializer()), entity.sourceJson)
        }.getOrNull() ?: return null
        return snapshots.firstOrNull { snapshot ->
            if (!snapshot.remoteHost.isNullOrBlank() || snapshot.modifiedEpochMs <= 0L) return@firstOrNull false
            val file = File(snapshot.absolutePath)
            file.isFile && (file.lastModified() != snapshot.modifiedEpochMs || file.length() != snapshot.sizeBytes) && !isLibraryItem(snapshot.absolutePath)
        }?.fileName
    }

    private fun localPathsOf(entity: PendingTransferEntity): List<String> =
        when (cancellableCatching("QueuedTransferSources: QueuedTransferSourceKind.valueOf") { QueuedTransferSourceKind.valueOf(entity.sourceKind) }.getOrNull()) {
            QueuedTransferSourceKind.LocalRoots -> absolutePathsFromEntity(entity)
            QueuedTransferSourceKind.Sources -> cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                json.decodeFromString(ListSerializer(QueuedSourceSnapshot.serializer()), entity.sourceJson)
            }.getOrDefault(emptyList()).filter { it.remoteHost.isNullOrBlank() }.map { it.absolutePath }
            null -> emptyList()
        }

    /**
     * Makes each queued local file real first and returns the paths of those that cannot be made. Library items beyond
     * [budgetBytes] are only looked up: they would leave the cache again before their turn, and the send exports them then.
     */
    suspend fun prepareLocalSources(
        entity: PendingTransferEntity,
        budgetBytes: Long = PhotosCachePolicy.MAX_BYTES,
        libraryItem: (String) -> PhotosAssetInfo? = PhotosAssets::at,
        isLibraryPath: (String) -> Boolean = ExternalFolders::isInPhotos,
        prepare: suspend (String) -> Unit
    ): List<String> {
        val failed = ArrayList<String>()
        var left = budgetBytes
        for (path in localPathsOf(entity)) {
            val item = libraryItem(path)
            if (item == null && isLibraryPath(path) && !SystemFileSystem.exists(Path(path))) {
                failed += path
                continue
            }
            val size = item?.sizeBytes ?: 0L
            if (size > left) continue
            left -= size
            try {
                prepare(path)
            } catch (e: IllegalStateException) {
                if (e is CancellationException) throw e
                failed += path
            }
        }
        return failed
    }

    class Split(val going: PendingTransferEntity, val aside: PendingTransferEntity)

    /** [entity] without [paths], and a second row [asideId] with only those; null when nothing would be left to send. */
    fun withoutPaths(entity: PendingTransferEntity, paths: Set<String>, asideId: String): Split? {
        fun <T> split(serializer: KSerializer<T>, pathOf: (T) -> String): Split? {
            val (aside, going) = json.decodeFromString(ListSerializer(serializer), entity.sourceJson).partition { pathOf(it) in paths }
            if (aside.isEmpty() || going.isEmpty()) return null
            return Split(
                entity.copy(sourceJson = json.encodeToString(ListSerializer(serializer), going)),
                entity.copy(id = asideId, sourceJson = json.encodeToString(ListSerializer(serializer), aside))
            )
        }
        return when (QueuedTransferSourceKind.entries.firstOrNull { it.name == entity.sourceKind }) {
            QueuedTransferSourceKind.LocalRoots -> split(String.serializer()) { it }
            QueuedTransferSourceKind.Sources -> split(QueuedSourceSnapshot.serializer()) { if (it.remoteHost.isNullOrBlank()) it.absolutePath else "" }
            null -> null
        }
    }

    /**
     * Name of the first queued local file that is gone from disk (after looking in the usual folders), or null. Remote sources are
     * not checked here, and a library item may have left the cache again: its upload exports it once more.
     */
    fun missingSourceName(
        entity: PendingTransferEntity,
        isLibraryItem: (String) -> Boolean = { PhotosAssets.at(it) != null }
    ): String? {
        val paths = localPathsOf(entity)
        val gone = paths.firstOrNull { !SystemFileSystem.exists(Path(healPathIfMissing(it))) && !isLibraryItem(it) } ?: return null
        return pathSummary(listOf(gone))
    }

    fun healPathIfMissing(rawPath: String): String {
        val path = Path(rawPath)
        if (SystemFileSystem.exists(path)) return rawPath
        val fileName = rawPath.substringAfterLast('/').substringAfterLast('\\')
        if (fileName.isBlank()) return rawPath
        val candidateDirs = listOf(
            "/storage/emulated/0/Pictures/Screenshots",
            "/storage/emulated/0/DCIM/Screenshots",
            "/storage/emulated/0/DCIM/Camera",
            "/storage/emulated/0/Download",
            "/storage/emulated/0/Pictures",
            "/storage/emulated/0/Documents",
            "/sdcard/Pictures/Screenshots",
            "/sdcard/Download"
        )
        for (dir in candidateDirs) {
            val candidate = Path("$dir/$fileName")
            if (SystemFileSystem.exists(candidate)) {
                return candidate.toString()
            }
        }
        return rawPath
    }

    fun healSnapshotIfMissing(snapshot: QueuedSourceSnapshot): QueuedSourceSnapshot {
        val healedPath = healPathIfMissing(snapshot.absolutePath)
        if (healedPath != snapshot.absolutePath) {
            val size = cancellableCatching("QueuedTransferSources: SystemFileSystem.metadataOrNull") { SystemFileSystem.metadataOrNull(Path(healedPath))?.size }.getOrNull()
            return snapshot.copy(
                absolutePath = healedPath,
                sizeBytes = size ?: snapshot.sizeBytes
            )
        }
        return snapshot
    }

    fun pathSummary(paths: List<String>): String =
        when (paths.size) {
            0 -> "Files"
            1 -> paths.first().substringAfterLast('/').substringAfterLast('\\')
            else -> "${paths.size} items"
        }

    fun fileSummary(sources: List<MultiCopySource>): String =
        when (sources.size) {
            0 -> "Files"
            1 -> sources.first().fileName
            else -> "${sources.size} files"
        }

    fun buildDisplayLabel(sourcePart: String, deviceNames: List<String>): String {
        val targetPart = when (deviceNames.size) {
            0 -> "devices"
            1 -> deviceNames.first()
            else -> "${deviceNames.size} devices"
        }
        return "$sourcePart → $targetPart"
    }

    /** Every file these queued sends read later, or null when a row cannot be read and any file might be one. */
    fun filesNeededBy(rows: List<PendingTransferEntity>): Set<String>? =
        rows.flatMapTo(mutableSetOf()) { row -> absolutePathsFromEntity(row).ifEmpty { return null } }

    fun absolutePathsFromEntity(entity: PendingTransferEntity): List<String> =
        when (cancellableCatching("QueuedTransferSources: QueuedTransferSourceKind.valueOf") { QueuedTransferSourceKind.valueOf(entity.sourceKind) }.getOrNull()) {
            QueuedTransferSourceKind.LocalRoots -> {
                cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                    json.decodeFromString(ListSerializer(String.serializer()), entity.sourceJson)
                }.getOrDefault(emptyList())
            }
            QueuedTransferSourceKind.Sources -> {
                cancellableCatching("QueuedTransferSources: json.decodeFromString") {
                    json.decodeFromString(
                        ListSerializer(QueuedSourceSnapshot.serializer()),
                        entity.sourceJson
                    )
                }.getOrDefault(emptyList()).map { it.absolutePath }
            }
            null -> emptyList()
        }

    fun MultiCopySource.toSnapshot(): QueuedSourceSnapshot =
        when (this) {
            is MultiCopySource.Local -> QueuedSourceSnapshot(
                fileName = fileName,
                sizeBytes = sizeBytes,
                absolutePath = absolutePath,
                relativeDestPath = relativeDestPath,
                modifiedEpochMs = File(absolutePath).lastModified().coerceAtLeast(0L),
                isDirectory = isDirectory,
                unlisted = listingError != null
            )
            is MultiCopySource.Remote -> QueuedSourceSnapshot(
                fileName = fileName,
                sizeBytes = sizeBytes,
                absolutePath = absolutePath,
                relativeDestPath = relativeDestPath,
                remoteHost = host,
                remotePort = port,
                modifiedEpochMs = modifiedEpochMs,
                isDirectory = isDirectory,
                unlisted = listingError != null
            )
        }

    fun QueuedSourceSnapshot.toSource(): MultiCopySource {
        val host = remoteHost?.trim().orEmpty()
        val notListed = if (unlisted) IOException(AppI18n.t("unable_to_open_folder")) else null
        return if (host.isNotEmpty() && remotePort != null) {
            MultiCopySource.Remote(
                fileName = fileName,
                sizeBytes = sizeBytes,
                absolutePath = absolutePath,
                host = host,
                port = remotePort,
                isDirectory = isDirectory,
                relativeDestPath = relativeDestPath,
                listingError = notListed,
                modifiedEpochMs = modifiedEpochMs
            )
        } else {
            MultiCopySource.Local(
                fileName = fileName,
                sizeBytes = sizeBytes,
                absolutePath = absolutePath,
                isDirectory = isDirectory,
                relativeDestPath = relativeDestPath,
                listingError = notListed
            )
        }
    }
}
