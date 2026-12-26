package com.fileapex.data.files

import com.fileapex.io.File
import com.fileapex.io.delete
import com.fileapex.io.exists
import com.fileapex.io.lastModified
import com.fileapex.io.list
import com.fileapex.io.listFiles
import com.fileapex.io.mkdirs
import com.fileapex.io.name
import com.fileapex.io.parentFile
import com.fileapex.io.tempDirectory
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.util.TimeUtils
import kotlinx.io.IOException

/** Private copies of photos without their location and camera details, for sending outside the owner's devices. */
object PhotoCopies {
    /** Longer than the longest guest link, so a copy another process still serves is never swept away. */
    private const val LEFTOVER_AGE_MS = 48 * 3_600_000L
    private val folder get() = File(tempDirectory(), "fileapex-clean-photos")

    /**
     * A copy to send instead of [photo], or null when [photo] can go as it is. The caller ends it with [discard].
     * Throws [PhotoNotCleanedException] for a photo that cannot be cleaned.
     */
    fun cleaned(photo: File): File? {
        val kind = PhotoStripper.kindOf(photo)
        if (kind == PhotoStripper.Kind.NotAPhoto) return null
        if (kind == PhotoStripper.Kind.OtherPhoto) throw PhotoNotCleanedException("not a type that can be cleaned")
        removeLeftovers()
        val dir = File(folder, secureRandomBytes(8).toHexString())
        if (!dir.mkdirs()) throw IOException("Could not create the folder for a photo copy")
        val copy = File(dir, photo.name)
        var kept = false
        try {
            kept = PhotoStripper.copy(photo, copy, kind)
        } finally {
            if (!kept) discard(copy)
        }
        return copy.takeIf { kept }
    }

    /** True when the copy is gone. Windows keeps a file that is still being read; the caller tries again later. */
    fun discard(copy: File): Boolean {
        if (copy.exists() && !copy.delete()) return false
        copy.parentFile?.let { if (it.list()?.isEmpty() == true) it.delete() }
        return true
    }

    /** Copies left by an app that was closed in the middle of a send. */
    private fun removeLeftovers() {
        val oldest = TimeUtils.now() - LEFTOVER_AGE_MS
        folder.listFiles()?.filter { it.lastModified() < oldest }?.forEach { dir ->
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
    }
}
