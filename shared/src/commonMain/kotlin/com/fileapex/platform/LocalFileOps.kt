package com.fileapex.platform

expect fun renameLocalEntry(absolutePath: String, newName: String): String

/** Packs every entry into one archive named [archiveBaseName].zip (or a free numbered name) in [destinationDirectory]. */
expect fun zipLocalEntries(absolutePaths: List<String>, destinationDirectory: String, archiveBaseName: String): String

expect fun unzipLocalEntry(absolutePath: String): String

expect fun copyLocalEntryInto(absolutePath: String, destinationDirectory: String)

/** Moves the entry into [destinationDirectory] as [targetName] (its own name unless a name clash chose another). */
expect fun moveLocalEntryInto(
    absolutePath: String,
    destinationDirectory: String,
    targetName: String = absolutePath.substringAfterLast('/').substringAfterLast('\\')
)

/** Creates [name] inside [parentDirectory] and returns its path; refuses a taken or invalid name. */
expect fun createLocalFolder(parentDirectory: String, name: String): String

expect fun decodeVideoPoster(absolutePath: String, maxEdge: Int): androidx.compose.ui.graphics.ImageBitmap?

/** What the platform can tell cheaply about one local file; null fields are unknown. */
data class LocalFileDetails(
    val createdEpochMs: Long?,
    val widthPx: Int?,
    val heightPx: Int?,
    val durationMs: Long?
)

/** Null when the path does not exist. Blocking: call off the main thread. */
expect fun readLocalFileDetails(absolutePath: String): LocalFileDetails?

data class LocalEntriesSize(val files: Int, val folders: Int, val bytes: Long)

/** Counts what a selection holds, folders walked. Blocking: call off the main thread. */
expect fun measureLocalEntries(absolutePaths: List<String>): LocalEntriesSize

/** A single path segment: not blank, not "." or "..", and no separator that could reach another folder. */
fun isValidEntryName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.isNotEmpty() && trimmed != "." && trimmed != ".." && '/' !in trimmed && '\\' !in trimmed
}
