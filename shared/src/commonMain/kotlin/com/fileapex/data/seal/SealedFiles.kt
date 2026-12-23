package com.fileapex.data.seal

import com.fileapex.data.db.seal.FieldSealer
import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.isFile
import com.fileapex.io.delete
import com.fileapex.io.path
import com.fileapex.io.parentFile
import com.fileapex.io.readText
import com.fileapex.io.renameTo
import com.fileapex.io.writeText
import com.fileapex.util.cancellableCatching

/** [SealedText] for whole files: written through a temp file and moved over the target. */
object SealedFiles {
    /** True when the text was sealed and written; false (file untouched) when no key is available yet. */
    fun writeFile(file: File, purpose: String, plain: String): Boolean {
        val sealed = if (plain.isEmpty()) "" else SealedText.seal(purpose, plain) ?: return false
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(sealed)
        if (!temp.renameTo(file)) {
            file.writeText(sealed)
            temp.delete()
        }
        return true
    }

    /** The file's text, empty when it is missing or locked. An older plain file is sealed in place. */
    fun readFile(file: File, purpose: String): String {
        if (!file.isFile) return ""
        val stored = cancellableCatching("SealedFiles: file.readText") { file.readText() }.getOrDefault("")
        if (stored.isEmpty()) return ""
        val plain = SealedText.open(purpose, stored) ?: return ""
        if (!stored.startsWith(FieldSealer.PREFIX)) cancellableCatching("SealedFiles: writeFile") { writeFile(file, purpose, plain) }
        return plain
    }
}
