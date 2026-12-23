package com.fileapex.domain.share

import com.fileapex.domain.backup.BackupFolderPresets
import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.writeText
import com.fileapex.platform.UniqueFileNames

/** Text or a link shared from another app, as a file in the share sheet's staging folder. The sheet removes the folder when it closes. */
object ShareTextFile {
    private const val MAX_STEM = 60
    private val url = Regex("""^https?://([^/?#\s]+)\S*$""", RegexOption.IGNORE_CASE)

    /** The path written, or null when [text] is blank. */
    fun write(folderPath: String, title: String?, text: String): String? {
        if (text.isBlank()) return null
        File(folderPath).mkdirs()
        val target = UniqueFileNames.resolveInDirectory(folderPath, "${stemOf(title, text)}.txt")
        File(target).writeText(text)
        return target
    }

    private fun stemOf(title: String?, text: String): String {
        val site = url.find(text.trim())?.groupValues?.get(1)
        return listOf(title, site, text.trim().lineSequence().first()).firstNotNullOfOrNull { usable(it) } ?: "Shared text"
    }

    private fun usable(name: String?): String? {
        val plain = name?.filter { !it.isISOControl() }?.trim('.', ' ')?.takeIf { it.isNotEmpty() } ?: return null
        return BackupFolderPresets.sanitizeFolderSegment(plain.take(MAX_STEM))
    }
}
