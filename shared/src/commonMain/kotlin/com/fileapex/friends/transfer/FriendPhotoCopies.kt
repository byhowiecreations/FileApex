package com.fileapex.friends.transfer

import com.fileapex.data.files.PhotoCopies
import com.fileapex.data.files.PhotoNotCleanedException
import com.fileapex.io.File
import com.fileapex.io.canRead
import com.fileapex.io.isFile

/** The files of one send, photos replaced by copies without their details. Copies made here end with their transfer. */
internal class FriendPhotoCopies private constructor(val files: List<File>, private val owned: Set<File>, val notCleaned: Int) {
    fun isOwned(file: File): Boolean = file in owned

    /** Passes [accepted] on and deletes the copies that will not be sent. */
    fun keeping(accepted: List<File>): List<File> {
        (owned - accepted.toSet()).forEach(::deleteOwnedFriendFile)
        return accepted
    }

    companion object {
        /** [owned] says that all of [files] are private copies already. Blocking. */
        fun of(files: List<File>, owned: Boolean, clean: Boolean): FriendPhotoCopies {
            if (!clean) return FriendPhotoCopies(files, if (owned) files.toSet() else emptySet(), 0)
            val ready = mutableListOf<File>()
            val copies = mutableSetOf<File>()
            var notCleaned = 0
            var finished = false
            try {
                for (file in files) {
                    val copy = try {
                        if (file.isFile && file.canRead()) PhotoCopies.cleaned(file) else null
                    } catch (_: PhotoNotCleanedException) {
                        notCleaned++
                        if (owned) deleteOwnedFriendFile(file)
                        continue
                    }
                    if (copy != null && owned) deleteOwnedFriendFile(file)
                    ready += copy ?: file
                    if (copy != null || owned) copies += copy ?: file
                }
                finished = true
            } finally {
                if (!finished) copies.forEach(::deleteOwnedFriendFile)
            }
            return FriendPhotoCopies(ready, copies, notCleaned)
        }
    }
}
