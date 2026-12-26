package com.fileapex.platform

/** Storage tools for one folder the owner picks, on hosts whose drives are too large to read whole each time. */
interface FolderScanner {
    /** Reads everything below [root]; [onProgress] gets the number of files so far. Stops when the coroutine is cancelled. */
    suspend fun scan(root: String, onProgress: (Int) -> Unit): StorageScan

    /** Leaves out files whose content is only in the cloud, because reading one would download it. */
    fun heldHere(files: List<StorageFileEntry>): List<StorageFileEntry> = files
}

/** Null where Tools reads the whole device and manages its trash. */
expect val folderScanner: FolderScanner?
