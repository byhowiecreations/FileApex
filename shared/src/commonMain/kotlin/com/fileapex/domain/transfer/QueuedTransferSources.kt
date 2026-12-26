package com.fileapex.domain.transfer

import com.fileapex.io.*
import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.QueuedSourceSnapshot
import com.fileapex.data.db.QueuedTransferSourceKind
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.PhotosAssets
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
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

    /** Makes each queued local file real first; one that cannot be made stays missing and is reported by [missingSourceName]. */
    suspend fun prepareLocalSources(entity: PendingTransferEntity, prepare: suspend (String) -> Unit) {
        for (path in localPathsOf(entity)) {
            try {
                prepare(path)
            } catch (e: IllegalStateException) {
                continue
            }
        }
    }

    /** Name of the first queued local file that is gone from disk (after looking in the usual folders), or null. Remote sources are not checked here. */
    fun missingSourceName(entity: PendingTransferEntity): String? {
        val paths = localPathsOf(entity)
        val gone = paths.firstOrNull { !SystemFileSystem.exists(Path(healPathIfMissing(it))) } ?: return null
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
