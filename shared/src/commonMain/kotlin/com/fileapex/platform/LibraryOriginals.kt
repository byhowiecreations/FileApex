package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.path
import kotlinx.coroutines.CancellationException

/**
 * Originals of the iPhone Photos library that a send reads later. They have no file until they are exported, and the cache
 * may drop an export nobody holds, so whoever keeps one for a while takes it here and lets it go once.
 */
class LibraryOriginals(
    private val isLibraryPath: (String) -> Boolean = ExternalFolders::isInPhotos,
    private val prepare: suspend (String) -> Unit = ::prepareLocalFileAccess,
    private val hold: (String) -> Unit = ::holdLocalFile,
    private val release: (String) -> Unit = { releaseLocalFile(it) },
    private val libraryItem: (String) -> PhotosAssetInfo? = PhotosAssets::at
) {
    /**
     * The library items of [files] that can wait for their turn to be exported, with the size the library gives. Not in it: an
     * item of unknown size, and with [clean] a picture, because its details are removed from the exported file before it is queued.
     */
    fun exportedLater(files: List<File>, clean: Boolean): Map<File, Long> = buildMap {
        for (file in files) {
            val item = libraryItem(file.path) ?: continue
            if (item.sizeBytes > 0L && !(clean && item.isImage)) put(file, item.sizeBytes)
        }
    }

    /** Runs [block] with the bytes of [file] in place when it is a library item; any other file is there already. */
    suspend fun <T> whileExported(file: File, block: suspend () -> T): T =
        if (isLibraryPath(file.path)) withLocalFile(file.path, prepare, hold, release, block) else block()

    /** Exports and holds the library items of [files]; one that cannot be exported is left out. Ordinary files are not in the result. */
    suspend fun holdAll(files: List<File>): Set<File> {
        val held = LinkedHashSet<File>()
        var finished = false
        try {
            for (file in files.filter { isLibraryPath(it.path) }.distinct()) {
                hold(file.path)
                held += file
                try {
                    prepare(file.path)
                } catch (e: IllegalStateException) {
                    if (e is CancellationException) throw e
                    println("LibraryOriginals: not exported :: ${e::class.simpleName}")
                    held -= file
                    release(file.path)
                }
            }
            finished = true
        } finally {
            if (!finished) held.forEach { release(it.path) }
        }
        return held
    }

    /** Lets go of [file] and returns true when it is a library item; any other file is the caller's to delete. */
    fun letGo(file: File): Boolean {
        if (!isLibraryPath(file.path)) return false
        release(file.path)
        return true
    }
}
