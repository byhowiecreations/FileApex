package com.fileapex.platform

import com.fileapex.util.PathUtils
import com.fileapex.io.*

/** The folder the owner chose to receive files in; files go into a FileApex folder inside it, never loose into it. */
object ReceiveFolder {
    fun usable(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || PathUtils.hasParentSegment(trimmed)) return false
        val dir = File(trimmed)
        return dir.isAbsolute && dir.isDirectory && dir.canWrite()
    }

    /** The folder as the owner reads it: `~` for the home folder on Mac and Linux, the full path on Windows and elsewhere. */
    fun displayLabel(dir: String, home: String, windows: Boolean): String {
        if (windows || home.isEmpty() || !dir.startsWith(home) || dir.getOrNull(home.length) !in listOf('/', '\\')) return dir
        return "~" + dir.removePrefix(home)
    }

    fun baseOrNull(path: String): File? = path.trim().takeIf { usable(it) }?.let { File(it) }

    /**
     * The chosen folder while it is there, otherwise [fallbackBase]; the FileApex folder inside is created on first use.
     * With [inSubfolder] off a usable chosen folder receives the files itself; the fallback always gets the FileApex folder.
     */
    fun resolve(chosen: String, fallbackBase: File, inSubfolder: Boolean = true): File {
        val base = baseOrNull(chosen)
        if (base != null && !inSubfolder) return base
        val dir = File(base ?: fallbackBase, DownloadsPaths.FOLDER_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }
}
