package com.fileapex.domain.transfer

import com.fileapex.platform.PhotosAssetInfo
import com.fileapex.platform.PhotosAssets
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * Re-reads size from disk so outbound uploads never declare a stale [MultiCopySource.sizeBytes].
 * An iPhone library item that has no file right now passes with the size the library gives: the send exports it when its turn comes.
 * Preserves [MultiCopySource.Local.relativeDestPath] from the expander / caller.
 */
fun MultiCopySource.Local.verifiedFromDisk(libraryItem: (String) -> PhotosAssetInfo? = PhotosAssets::at): MultiCopySource.Local {
    val path = Path(absolutePath)
    if (!SystemFileSystem.exists(path)) {
        val item = checkNotNull(libraryItem(absolutePath)) { "Missing local file: $absolutePath" }
        return copy(sizeBytes = item.sizeBytes.takeIf { it > 0L } ?: sizeBytes)
    }
    val metadata = SystemFileSystem.metadataOrNull(path)
    check(metadata != null) { "Missing local file: $absolutePath" }
    return if (metadata.isDirectory) {
        copy(
            fileName = path.name,
            sizeBytes = 0L,
            isDirectory = true
        )
    } else {
        copy(
            fileName = path.name,
            sizeBytes = metadata.size.coerceAtLeast(0L),
            isDirectory = false
        )
    }
}

fun List<MultiCopySource>.verifiedFromDisk(libraryItem: (String) -> PhotosAssetInfo? = PhotosAssets::at): List<MultiCopySource> = map { source ->
    when (source) {
        is MultiCopySource.Local -> source.verifiedFromDisk(libraryItem)
        is MultiCopySource.Remote -> source
    }
}
