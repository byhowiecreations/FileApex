package com.fileapex.friends.transfer

import com.fileapex.data.files.PhotoCopies
import com.fileapex.data.files.PhotoNotCleanedException
import com.fileapex.io.File
import com.fileapex.io.canRead
import com.fileapex.io.isFile
import com.fileapex.platform.LibraryOriginals

/** The files of one send, photos replaced by copies without their details. Copies made here end with their transfer. */
internal class FriendPhotoCopies private constructor(val files: List<File>, private val owned: Set<File>, val notCleaned: Int, private val originals: LibraryOriginals) {
    fun isOwned(file: File): Boolean = file in owned

    /** Passes [accepted] on and deletes the copies that will not be sent. */
    fun keeping(accepted: List<File>): List<File> {
        (owned - accepted.toSet()).forEach { deleteOwnedFriendFile(it, originals) }
        return accepted
    }

    companion object {
        /** [owned] says that all of [files] are private copies already; [held] are library originals this send lets go of. Blocking. */
        fun of(
            files: List<File>,
            owned: Boolean,
            clean: Boolean,
            held: Set<File> = emptySet(),
            originals: LibraryOriginals = LibraryOriginals()
        ): FriendPhotoCopies {
            val ending = if (owned) files.toSet() else held
            if (!clean) return FriendPhotoCopies(files, ending, 0, originals)
            val waiting = held.toMutableSet()
            val ready = mutableListOf<File>()
            val copies = mutableSetOf<File>()
            var notCleaned = 0
            var finished = false
            try {
                for (file in files) {
                    val ends = file in ending
                    val copy = try {
                        if (file.isFile && file.canRead()) PhotoCopies.cleaned(file) else null
                    } catch (_: PhotoNotCleanedException) {
                        notCleaned++
                        if (ends) deleteOwnedFriendFile(file, originals)
                        waiting -= file
                        continue
                    }
                    if (copy != null && ends) deleteOwnedFriendFile(file, originals)
                    waiting -= file
                    ready += copy ?: file
                    if (copy != null || ends) copies += copy ?: file
                }
                finished = true
            } finally {
                if (!finished) (copies + waiting).forEach { deleteOwnedFriendFile(it, originals) }
            }
            return FriendPhotoCopies(ready, copies, notCleaned, originals)
        }
    }
}
