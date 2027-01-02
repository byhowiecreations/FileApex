package com.fileapex.domain.transfer

import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.io.*
import kotlinx.io.IOException
import com.fileapex.platform.PhotosAssetInfo
import com.fileapex.platform.PhotosAssets
import com.fileapex.platform.scanVirtualFolder
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import com.fileapex.util.cancellableCatching

/**
 * Expand local drop/send roots into a flat file list that keeps relative folders
 * under each top-level name.
 *
 * Desktop drag-and-drop (and any other path list) must call this before
 * [TransferManager.sendToDevices]. Do not re-implement directory walks in UI layers.
 */
object LocalTransferTree {
    /**
     * Expands absolute file and directory paths into [MultiCopySource.Local] entries.
     * Each directory becomes a same-named root folder via [MultiCopySource.relativeDestPath]
     * (`Photos/vacation/a.jpg`). Empty directories contribute no entries.
     */
    fun expandAbsolutePaths(
        absolutePaths: List<String>,
        libraryItem: (String) -> PhotosAssetInfo? = PhotosAssets::at,
        virtualScan: (String) -> Pair<List<RemoteFileItem>, List<RemoteFileItem>>? = ::scanVirtualFolder
    ): List<MultiCopySource.Local> {
        val out = ArrayList<MultiCopySource.Local>()
        val visitedPaths = HashSet<String>()
        for (raw in absolutePaths) {
            val path = Path(raw)
            if (!SystemFileSystem.exists(path)) {
                // An iPhone library item has no file until the send exports it.
                val item = libraryItem(raw) ?: continue
                out += MultiCopySource.Local(path.name, item.sizeBytes.coerceAtLeast(0L), path.toString(), false, path.name)
                continue
            }
            val metadata = SystemFileSystem.metadataOrNull(path) ?: continue
            if (metadata.isDirectory) {
                out += MultiCopySource.Local(
                    fileName = path.name,
                    sizeBytes = 0L,
                    absolutePath = path.toString(),
                    isDirectory = true,
                    relativeDestPath = path.name
                )
                expandDirectory(
                    dir = path,
                    relativePrefix = path.name,
                    visitedPaths = visitedPaths,
                    out = out,
                    virtualScan = virtualScan
                )
            } else {
                out += MultiCopySource.Local(
                    fileName = path.name,
                    sizeBytes = metadata.size.coerceAtLeast(0L),
                    absolutePath = path.toString(),
                    isDirectory = false,
                    relativeDestPath = path.name
                )
            }
        }
        return out
    }

    /** What of [absolutePaths] can be sent, and what is no longer there. */
    fun splitAvailable(
        absolutePaths: List<String>,
        libraryItem: (String) -> PhotosAssetInfo? = PhotosAssets::at
    ): Pair<List<String>, List<String>> = absolutePaths.partition { path ->
        cancellableCatching("LocalTransferTree splitAvailable") { SystemFileSystem.exists(Path(path)) || libraryItem(path) != null }.getOrDefault(false)
    }

    /** Lists [folder] again, for one whose content could not be read before. */
    fun relist(folder: MultiCopySource.Local): List<MultiCopySource.Local> {
        val out = arrayListOf(folder.copy(listingError = null))
        expandDirectory(Path(folder.absolutePath), folder.relativeDestPath, HashSet(), out, ::scanVirtualFolder)
        return out
    }

    private fun expandDirectory(
        dir: Path,
        relativePrefix: String,
        visitedPaths: MutableSet<String>,
        out: MutableList<MultiCopySource.Local>,
        virtualScan: (String) -> Pair<List<RemoteFileItem>, List<RemoteFileItem>>?
    ) {
        virtualScan(dir.toString())?.let { (folders, files) ->
            for (folder in folders) {
                val relative = "$relativePrefix/${folder.name}"
                out += MultiCopySource.Local(folder.name, 0L, folder.absolutePath, true, relative)
                expandDirectory(Path(folder.absolutePath), relative, visitedPaths, out, virtualScan)
            }
            for (file in files) {
                out += MultiCopySource.Local(file.name, file.sizeBytes.coerceAtLeast(0L), file.absolutePath, false, "$relativePrefix/${file.name}")
            }
            return
        }
        val canonical = cancellableCatching("LocalTransferTree: File") { File(dir.toString()).canonicalPath }.getOrDefault(dir.toString())
        if (!visitedPaths.add(canonical)) return

        // SystemFileSystem.list answers an unreadable folder with an empty list; this one says null.
        val children = File(dir.toString()).listFiles()
        if (children == null) {
            // The entry for this folder was added last, right before the walk went into it.
            out[out.lastIndex] = out.last().copy(listingError = IOException(AppI18n.t("unable_to_open_folder")))
            return
        }
        for (child in children.map { Path(it.path) }) {
            if (isIgnoredTransferFile(child.name)) continue
            val metadata = SystemFileSystem.metadataOrNull(child) ?: continue
            val relative = "$relativePrefix/${child.name}"
            if (metadata.isDirectory) {
                out += MultiCopySource.Local(
                    fileName = child.name,
                    sizeBytes = 0L,
                    absolutePath = child.toString(),
                    isDirectory = true,
                    relativeDestPath = relative
                )
                expandDirectory(child, relative, visitedPaths, out, virtualScan)
            } else {
                out += MultiCopySource.Local(
                    fileName = child.name,
                    sizeBytes = metadata.size.coerceAtLeast(0L),
                    absolutePath = child.toString(),
                    isDirectory = false,
                    relativeDestPath = relative
                )
            }
        }
    }

    fun isIgnoredTransferFile(name: String): Boolean {
        if (name.equals(".DS_Store", ignoreCase = true)) return true
        if (name.startsWith("._")) return true
        if (name.equals("Thumbs.db", ignoreCase = true)) return true
        if (name.equals("desktop.ini", ignoreCase = true)) return true
        if (name.equals(".Spotlight-V100", ignoreCase = true)) return true
        if (name.equals(".Trashes", ignoreCase = true)) return true
        if (name.equals(".fseventsd", ignoreCase = true)) return true
        if (com.fileapex.network.SocketFileStreamer.isTransferScratchFile(name)) return true
        return false
    }
}
