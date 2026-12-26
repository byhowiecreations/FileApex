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
fun isValidEntryName(name: String, folder: String = ""): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || '/' in trimmed || '\\' in trimmed) return false
    return !isWindowsPath(folder) || isWindowsName(trimmed)
}

private fun isWindowsPath(path: String) = path.length > 1 && path[1] == ':' && path[0].isLetter()

/** Windows refuses these, or, for a dot at the end, quietly takes another name. */
private fun isWindowsName(name: String): Boolean =
    name.none { it in "<>:\"|?*" || it < ' ' } && !name.endsWith('.') && !WINDOWS_DEVICES.matches(name.substringBefore('.').trim())

private val WINDOWS_DEVICES = Regex("(?i)con|prn|aux|nul|(com|lpt)[1-9]")

/** [text] with every accent stored the short way, so a name written by a Mac tool equals the same name from elsewhere. */
expect fun composedAccents(text: String): String
