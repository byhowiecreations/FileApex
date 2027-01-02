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

internal fun isWindowsPath(path: String): Boolean =
    (path.length > 1 && path[1] == ':' && path[0].isLetter()) || path.startsWith("\\\\")

/** Windows refuses these, or, for a dot at the end, quietly takes another name. */
private fun isWindowsName(name: String): Boolean =
    name.none { it in "<>:\"|?*" || it < ' ' } && !name.endsWith('.') && !WINDOWS_DEVICES.matches(name.substringBefore('.').trim())

private val WINDOWS_DEVICES = Regex("(?i)con|prn|aux|nul|(com|lpt)[1-9]")
private const val DEFAULT_MAX_ENTRY_NAME_LENGTH = 160
private const val MAX_ENTRY_NAME_UTF8_BYTES = 200

/**
 * Turns [raw] into a single file or folder name this computer can store, replacing forbidden characters with `_`
 * and keeping the extension. Names the receiving computer can already store are returned unchanged.
 */
fun storableEntryName(
    raw: String,
    folder: String = "",
    windowsRules: Boolean = isWindowsPath(folder) || isWindowsHost(),
    maxLength: Int = DEFAULT_MAX_ENTRY_NAME_LENGTH
): String {
    var name = buildString(raw.length) {
        for (ch in raw) {
            val forbidden = ch == '\u0000' || ch == '/' || ch == '\\' ||
                (windowsRules && (ch in "<>:\"|?*" || ch < ' '))
            append(if (forbidden) '_' else ch)
        }
    }
    if (windowsRules) name = name.trimEnd('.', ' ')
    if (name.isEmpty() || name == "." || name == "..") return "file"
    if (name.length > maxLength || name.encodeToByteArray().size > MAX_ENTRY_NAME_UTF8_BYTES) {
        name = truncateKeepingExtension(name, maxLength, windowsRules)
    }
    if (windowsRules && WINDOWS_DEVICES.matches(name.substringBefore('.').trim())) {
        name = "file_$name"
        if (name.length > maxLength || name.encodeToByteArray().size > MAX_ENTRY_NAME_UTF8_BYTES) {
            name = truncateKeepingExtension(name, maxLength, windowsRules)
        }
    }
    return if (name.isEmpty() || name == "." || name == "..") "file" else name
}

/** Cleans each segment of a relative path while preserving its folder structure. */
fun storableRelativePath(
    relative: String,
    folder: String = "",
    windowsRules: Boolean = isWindowsPath(folder) || isWindowsHost()
): String = relative.split('/', '\\')
    .filter { it.isNotEmpty() }
    .joinToString("/") { storableEntryName(it, folder, windowsRules) }

/** Cleans every segment of an absolute or relative local path after its drive or root prefix. */
fun storableLocalPath(
    path: String,
    windowsRules: Boolean = isWindowsPath(path) || isWindowsHost()
): String {
    if (!windowsRules && '\u0000' !in path) return path
    val prefix = when {
        path.startsWith("\\\\") -> {
            val rest = path.removePrefix("\\\\")
            val parts = rest.split('\\', '/').filter { it.isNotEmpty() }
            if (parts.size >= 2) "\\\\${parts[0]}\\${parts[1]}\\" else "\\\\"
        }
        path.length > 2 && path[1] == ':' && path[0].isLetter() && (path[2] == '/' || path[2] == '\\') -> path.substring(0, 3)
        path.length > 1 && path[1] == ':' && path[0].isLetter() -> path.substring(0, 2)
        path.startsWith("/") -> "/"
        else -> ""
    }
    val tail = path.removePrefix(prefix)
    if (tail.isEmpty()) return path
    val sep = if ('\\' in path && '/' !in tail) "\\" else "/"
    val cleaned = tail.split('/', '\\').filter { it.isNotEmpty() }.joinToString(sep) { storableEntryName(it, path, windowsRules) }
    return prefix + cleaned
}

private fun truncateKeepingExtension(name: String, maxLength: Int, windowsRules: Boolean): String {
    val dot = name.lastIndexOf('.')
    val hasExt = dot > 0 && name.length - dot in 2..20 && name.length - dot < maxLength
    if (!hasExt) {
        return takeWithinLimits(name, maxLength, MAX_ENTRY_NAME_UTF8_BYTES, windowsRules)
    }
    val ext = name.substring(dot)
    val extBytes = ext.encodeToByteArray().size
    val base = takeWithinLimits(
        name.substring(0, dot),
        maxLength - ext.length,
        (MAX_ENTRY_NAME_UTF8_BYTES - extBytes).coerceAtLeast(1),
        windowsRules
    )
    return if (base.isEmpty()) "file$ext".take(maxLength) else "$base$ext"
}

private fun takeWithinLimits(text: String, maxChars: Int, maxUtf8Bytes: Int, windowsRules: Boolean): String {
    val out = StringBuilder()
    var bytes = 0
    var i = 0
    while (i < text.length && out.length < maxChars) {
        val ch = text[i]
        val end = if (ch.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) i + 2 else i + 1
        val piece = text.substring(i, end)
        val pieceBytes = piece.encodeToByteArray().size
        if (out.length + piece.length > maxChars || bytes + pieceBytes > maxUtf8Bytes) break
        out.append(piece)
        bytes += pieceBytes
        i = end
    }
    return out.toString().let { if (windowsRules) it.trimEnd('.', ' ') else it }
}

/** [text] with every accent stored the short way, so a name written by a Mac tool equals the same name from elsewhere. */
expect fun composedAccents(text: String): String
