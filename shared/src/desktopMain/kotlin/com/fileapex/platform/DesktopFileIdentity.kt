package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.io.IOException
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/** Which file a staged item is ([key]: device and inode, or volume serial and file index) and where to look for it ([hint]: the Windows drive). */
data class DesktopFileIdentity(val key: String, val hint: String?)

sealed interface DesktopFileWhereabouts {
    data object Same : DesktopFileWhereabouts
    data class Moved(val path: String, val identity: DesktopFileIdentity?) : DesktopFileWhereabouts
    data object Gone : DesktopFileWhereabouts
}

/** One desktop's way to name a file and to search for it after it moved. All of it reads the disk: never on the UI thread. */
internal interface DesktopFileIdentityProbe {
    fun keyOf(path: String): String?
    fun hintFor(path: String): String?
    fun find(identity: DesktopFileIdentity): String?
}

/**
 * Follows staged items through renames and moves. A file counts as the same only when its key matches, so a different
 * file put at the old path is never taken, and a file found in the Trash or Recycle Bin counts as gone.
 */
internal object DesktopFileLocator {
    private val platformProbe: DesktopFileIdentityProbe by lazy {
        when {
            DesktopPlatformPaths.isWindows() -> WindowsFileIdentityProbe
            DesktopPlatformPaths.isMacOs() -> MacFileIdentityProbe
            else -> UnixFileIdentityProbe
        }
    }

    fun capture(path: String, probe: DesktopFileIdentityProbe = platformProbe): DesktopFileIdentity? {
        val key = probe.keyOf(path) ?: return null
        return DesktopFileIdentity(key, probe.hintFor(path))
    }

    fun locate(lastPath: String, identity: DesktopFileIdentity, probe: DesktopFileIdentityProbe = platformProbe): DesktopFileWhereabouts {
        if (probe.keyOf(lastPath) == identity.key && !isInTrash(lastPath)) return DesktopFileWhereabouts.Same
        val found = sequenceOf({ probe.find(identity) }, { sameFolderMatch(lastPath, identity.key, probe) })
            .mapNotNull { it() }
            .firstOrNull { it != lastPath && !isInTrash(it) && probe.keyOf(it) == identity.key }
            ?: return DesktopFileWhereabouts.Gone
        return DesktopFileWhereabouts.Moved(found, capture(found, probe))
    }

    /** A rename in place, found on every desktop without native help (Linux cannot reopen a file by inode without root). */
    private fun sameFolderMatch(lastPath: String, key: String, probe: DesktopFileIdentityProbe): String? =
        File(lastPath).parentFile?.listFiles()?.firstOrNull { probe.keyOf(it.path) == key }?.path

    fun isInTrash(path: String): Boolean {
        val parts = path.split('/', '\\').filter { it.isNotEmpty() }
        return parts.withIndex().any { (i, part) ->
            part == ".Trash" || part == ".Trashes" || part.startsWith(".Trash-") ||
                part.equals("\$Recycle.Bin", ignoreCase = true) ||
                (part == "Trash" && i >= 2 && parts[i - 1] == "share" && parts[i - 2] == ".local")
        }
    }
}

/** Mac and Linux: the file key from the file system (device and inode), no native code. */
internal object UnixFileIdentityProbe : DesktopFileIdentityProbe {
    override fun keyOf(path: String): String? = try {
        Files.readAttributes(Path.of(path), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()?.toString()
    } catch (_: IOException) {
        null
    } catch (_: InvalidPathException) {
        null
    }

    override fun hintFor(path: String): String? = null

    override fun find(identity: DesktopFileIdentity): String? = null
}

/** Mac: the file key (device and file number) proves which file it is and finds it after a move anywhere on its volume. */
internal object MacFileIdentityProbe : DesktopFileIdentityProbe {
    /** How the JDK writes a Unix file key: the device in hex, the file number in decimal. */
    private val unixKey = Regex("""\(dev=([0-9a-f]+),ino=([0-9]+)\)""")

    override fun keyOf(path: String): String? = UnixFileIdentityProbe.keyOf(path)

    override fun hintFor(path: String): String? = null

    override fun find(identity: DesktopFileIdentity): String? {
        val match = unixKey.matchEntire(identity.key) ?: return null
        val device = match.groupValues[1].toLongOrNull(16) ?: return null
        val fileNumber = match.groupValues[2].toLongOrNull() ?: return null
        return DesktopMacTrayBridge.filePathById(device, fileNumber)
    }
}

private interface FileIdKernel32 : StdCallLibrary {
    fun CreateFileW(name: WString, access: Int, share: Int, security: Pointer?, disposition: Int, flags: Int, template: Pointer?): Pointer?
    fun GetFileInformationByHandle(handle: Pointer, info: Pointer): Boolean
    fun OpenFileById(volumeHint: Pointer, fileId: Pointer, access: Int, share: Int, security: Pointer?, flags: Int): Pointer?
    fun GetFinalPathNameByHandleW(handle: Pointer, buffer: CharArray, size: Int, flags: Int): Int
    fun CloseHandle(handle: Pointer): Boolean
}

/**
 * Windows: the volume serial and NTFS file index name the file; [OpenFileById] on the volume in [DesktopFileIdentity.hint]
 * reopens it after a rename or move on the same drive and reads where it is now.
 */
internal object WindowsFileIdentityProbe : DesktopFileIdentityProbe {
    private const val FILE_READ_ATTRIBUTES = 0x80
    private const val SHARE_ALL = 0x1 or 0x2 or 0x4
    private const val OPEN_EXISTING = 3
    private const val FILE_FLAG_BACKUP_SEMANTICS = 0x02000000
    private const val INFO_SIZE = 52L
    private const val SERIAL_OFFSET = 28L
    private const val INDEX_HIGH_OFFSET = 44L
    private const val INDEX_LOW_OFFSET = 48L
    private const val ID_DESCRIPTOR_SIZE = 24
    private const val PATH_CHARS = 32_768

    private val kernel32: FileIdKernel32 by lazy { Native.load("kernel32", FileIdKernel32::class.java) }

    private fun valid(handle: Pointer?): Pointer? = handle?.takeIf { Pointer.nativeValue(it) != -1L && Pointer.nativeValue(it) != 0L }

    private inline fun <T> withHandle(handle: Pointer?, block: (Pointer) -> T?): T? {
        val open = valid(handle) ?: return null
        return try {
            block(open)
        } finally {
            kernel32.CloseHandle(open)
        }
    }

    private fun open(path: String): Pointer? =
        kernel32.CreateFileW(WString(path), FILE_READ_ATTRIBUTES, SHARE_ALL, null, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS, null)

    override fun keyOf(path: String): String? = cancellableCatching("WindowsFileIdentityProbe keyOf") {
        withHandle(open(path)) { handle ->
            val info = Memory(INFO_SIZE)
            if (!kernel32.GetFileInformationByHandle(handle, info)) return@withHandle null
            val index = (info.getInt(INDEX_HIGH_OFFSET).toLong() shl 32) or (info.getInt(INDEX_LOW_OFFSET).toLong() and 0xFFFFFFFFL)
            "%08x:%016x".format(info.getInt(SERIAL_OFFSET), index)
        }
    }.getOrNull()

    override fun hintFor(path: String): String? = cancellableCatching("WindowsFileIdentityProbe hintFor") {
        Path.of(path).root?.toString()
    }.getOrNull()

    override fun find(identity: DesktopFileIdentity): String? = cancellableCatching("WindowsFileIdentityProbe find") {
        val volume = identity.hint ?: return@cancellableCatching null
        val index = identity.key.substringAfter(':', "").toULongOrNull(16)?.toLong() ?: return@cancellableCatching null
        withHandle(open(volume)) { volumeHandle ->
            val descriptor = Memory(ID_DESCRIPTOR_SIZE.toLong()).apply {
                clear()
                setInt(0, ID_DESCRIPTOR_SIZE)
                setInt(4, 0)
                setLong(8, index)
            }
            withHandle(kernel32.OpenFileById(volumeHandle, descriptor, FILE_READ_ATTRIBUTES, SHARE_ALL, null, FILE_FLAG_BACKUP_SEMANTICS)) { file ->
                val buffer = CharArray(PATH_CHARS)
                val length = kernel32.GetFinalPathNameByHandleW(file, buffer, buffer.size, 0)
                if (length <= 0 || length >= buffer.size) null else plainPath(String(buffer, 0, length))
            }
        }
    }.getOrNull()

    /** GetFinalPathNameByHandle answers with the long-path prefix. */
    private fun plainPath(path: String): String = when {
        path.startsWith("\\\\?\\UNC\\") -> "\\\\" + path.removePrefix("\\\\?\\UNC\\")
        path.startsWith("\\\\?\\") -> path.removePrefix("\\\\?\\")
        else -> path
    }
}
