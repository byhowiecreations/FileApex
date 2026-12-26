package com.fileapex.platform

import com.fileapex.data.files.guessMimeType
import com.fileapex.data.files.isHiddenEntry
import com.fileapex.io.arrivedAt
import com.fileapex.util.cancellableCatching
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.PriorityQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

actual val folderScanner: FolderScanner? = DesktopFolderScanner()

/**
 * Reads one folder of a computer. Links are not followed and hidden files are left out, like in a listing. Files under
 * [smallestListed] count in the folder sizes only, and at most [mostListed] files are kept, the largest, to bound memory.
 */
internal class DesktopFolderScanner(
    private val home: File = File(System.getProperty("user.home").orEmpty()),
    private val mac: Boolean = DesktopPlatformPaths.isMacOs(),
    private val smallestListed: Long = 16L * 1024,
    private val mostListed: Int = 400_000,
    private val sameDrive: (folder: Path, child: Path) -> Boolean = ::onSameDrive
) : FolderScanner {
    override suspend fun scan(root: String, onProgress: (Int) -> Unit): StorageScan {
        val folder = File(root)
        val walk = Walk(onProgress)
        walk.visit(folder.toPath(), isRoot = true)
        val total = folder.totalSpace
        val usage = StorageUsage(total, (total - folder.usableSpace).coerceAtLeast(0L))
        return storageScanOf(usage, walk.listed.toList(), walk.folders, walk.unreadable)
    }

    private inner class Walk(private val onProgress: (Int) -> Unit) {
        val listed = PriorityQueue<StorageFileEntry>(compareBy { it.sizeBytes })
        val folders = HashMap<String, FolderUsage>()
        var unreadable = 0
        private var files = 0

        /** Bytes and files below [dir]. */
        suspend fun visit(dir: Path, isRoot: Boolean = false, inPackage: Boolean = false): Pair<Long, Int> {
            coroutineContext.ensureActive()
            var bytes = 0L
            var count = 0
            for (child in childrenOf(dir)) {
                val attributes = attributesOf(child) ?: continue
                if (attributes.isDirectory) {
                    if (skips(child, inDriveRoot = isRoot && dir.parent == null) || !sameDrive(dir, child)) continue
                    val closed = isPackage(child)
                    val (below, belowCount) = visit(child, inPackage = inPackage || closed)
                    bytes += below
                    count += belowCount
                    if (closed && !inPackage && below > 0) keep(child, below, attributes)
                } else if (attributes.isRegularFile && attributes.size() > 0 && !isHidden(child)) {
                    bytes += attributes.size()
                    count++
                    onProgress(++files)
                    if (attributes.size() >= smallestListed && !inPackage) keep(child, attributes.size(), attributes)
                }
            }
            if (count > 0) slashed(dir).trimEnd('/').let { folders[it] = FolderUsage(it, bytes, count) }
            return bytes to count
        }

        private fun childrenOf(dir: Path): List<Path> = try {
            Files.newDirectoryStream(dir).use { it.toList() }
        } catch (_: IOException) {
            unreadable++
            emptyList()
        }

        private fun keep(path: Path, size: Long, attributes: BasicFileAttributes) {
            val name = path.fileName.toString()
            listed += StorageFileEntry(slashed(path), name, size, attributes.lastModifiedTime().toMillis(), guessMimeType(name), path.toFile().arrivedAt())
            if (listed.size > mostListed) listed.poll()
        }
    }

    private fun attributesOf(path: Path): BasicFileAttributes? = try {
        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (_: IOException) {
        null
    }

    private fun isHidden(path: Path): Boolean =
        isHiddenEntry(path.fileName.toString(), dosHidden = DesktopPlatformPaths.isWindows() && path.toFile().isHidden)

    /** The system's own folders at the top of a drive, other drives that show up there, and the Mac's hidden Library. */
    private fun skips(path: Path, inDriveRoot: Boolean): Boolean =
        isHidden(path) || (inDriveRoot && path.fileName.toString() in NOT_OF_THIS_DRIVE) || (mac && path == home.toPath().resolve("Library"))

    /** An app or a photo library is a folder that Mac shows as one item. Taking a file out of it would break it. */
    private fun isPackage(path: Path): Boolean = mac && path.fileName.toString().substringAfterLast('.', "").lowercase() in PACKAGES

    private fun slashed(path: Path): String = if (DesktopPlatformPaths.isWindows()) path.toString().replace('\\', '/') else path.toString()

    override fun heldHere(files: List<StorageFileEntry>): List<StorageFileEntry> {
        if (!mac) return files
        val away = files.chunked(STAT_BATCH).flatMapTo(HashSet()) { batch -> cloudOnly(batch.map { it.path }) }
        return files.filterNot { it.path in away }
    }

    /** iCloud files that are not downloaded carry the "dataless" flag, which Java does not show. */
    private fun cloudOnly(paths: List<String>): List<String> = cancellableCatching("DesktopFolderScanner cloudOnly") {
        val process = ProcessBuilder(listOf("/usr/bin/stat", "-f", "%f %N") + paths).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val lines = process.inputStream.bufferedReader().readLines()
        process.waitFor(STAT_SECONDS, TimeUnit.SECONDS)
        lines.filter { line -> (line.substringBefore(' ').toLongOrNull() ?: 0L) and DATALESS != 0L }.map { it.substringAfter(' ') }
    }.getOrDefault(emptyList())

    private companion object {
        val PACKAGES = setOf("app", "photoslibrary", "musiclibrary", "tvlibrary", "imovielibrary", "fcpbundle", "logicx", "band", "bundle", "framework", "plugin", "xcarchive", "sparsebundle", "pvm", "vmwarevm", "utm")
        val NOT_OF_THIS_DRIVE = setOf("proc", "sys", "dev", "run", "mnt", "media", "Volumes", "System", "lost+found", "System Volume Information", "Windows")
        const val DATALESS = 0x40000000L
        const val STAT_BATCH = 500
        const val STAT_SECONDS = 30L
    }
}

/** Volumes of one Mac disk share their space and show up as one drive (`disk3s1s1` and `disk3s5`); elsewhere a partition is its own. */
internal fun driveFamily(store: String): String = MAC_DISK.find(store)?.value ?: store

private val MAC_DISK = Regex("^/dev/disk\\d+")

/** A network share or another disk mounted inside a folder is not part of it. A Windows junction leads elsewhere, or in circles. */
private fun onSameDrive(folder: Path, child: Path): Boolean = try {
    if (DesktopPlatformPaths.isWindows()) {
        !Files.readAttributes(child, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isOther || child.toRealPath() == child.toAbsolutePath().normalize()
    } else {
        Files.getAttribute(folder, "unix:dev") == Files.getAttribute(child, "unix:dev") ||
            driveFamily(Files.getFileStore(folder).name()) == driveFamily(Files.getFileStore(child).name())
    }
} catch (_: IOException) {
    // Not decided here: reading the folder fails next and counts it as unreadable.
    true
}
