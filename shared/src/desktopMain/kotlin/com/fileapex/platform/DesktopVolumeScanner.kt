package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File

internal data class VolumeCandidate(val path: String, val label: String, val isRemovable: Boolean = false, val device: String? = null)

/** Finds the mounted drives of a desktop; the parsers take their input as arguments so they run on any machine. */
internal object DesktopVolumeScanner {
    private val pseudoFilesystems = setOf(
        "tmpfs", "devtmpfs", "proc", "sysfs", "cgroup", "cgroup2", "overlay", "squashfs", "devpts", "securityfs",
        "pstore", "bpf", "debugfs", "tracefs", "configfs", "fusectl", "mqueue", "hugetlbfs", "ramfs", "autofs", "efivarfs"
    )

    fun linux(mountInfoLines: List<String>, user: String): List<VolumeCandidate> {
        val parents = listOf("/media/$user/", "/run/media/$user/", "/mnt/")
        return mountInfoLines.mapNotNull { line ->
            val fields = line.split(' ')
            val separator = fields.indexOf("-")
            if (fields.size < 7 || separator < 6) return@mapNotNull null
            if (fields[separator + 1] in pseudoFilesystems) return@mapNotNull null
            val point = unescapeMountPoint(fields[4])
            val parent = parents.firstOrNull { point.startsWith(it) } ?: return@mapNotNull null
            val name = point.removePrefix(parent)
            if (name.isEmpty() || '/' in name) return@mapNotNull null
            VolumeCandidate(point, name, isRemovable = !point.startsWith("/mnt/"), device = fields[separator + 2])
        }.distinctBy { it.path }
    }

    fun mac(
        volumePaths: List<String>,
        hiddenMountPoints: Set<String> = emptySet(),
        isBootDiskAlias: (String) -> Boolean
    ): List<VolumeCandidate> =
        volumePaths.filterNot(isBootDiskAlias).filterNot { it in hiddenMountPoints }.map { VolumeCandidate(it, it.substringAfterLast('/'), isRemovable = true) }

    /** Mount points the system keeps out of Finder (the recovery volume, automounts); `mount` marks them `nobrowse`. */
    fun macHiddenMountPoints(mountOutput: List<String>): Set<String> = mountOutput.mapNotNull { line ->
        val on = line.indexOf(" on ")
        val options = line.lastIndexOf(" (")
        if (on < 0 || options < on || !line.endsWith(")")) return@mapNotNull null
        val flags = line.substring(options + 2, line.length - 1).split(',').map { it.trim() }
        if ("nobrowse" in flags) line.substring(on + 4, options) else null
    }.toSet()

    private fun macMountOutput(): List<String> {
        val process = ProcessBuilder("/sbin/mount").redirectErrorStream(true).start()
        val lines = process.inputStream.bufferedReader().readLines()
        process.waitFor()
        return lines
    }

    fun windows(roots: List<File>, isReady: (File) -> Boolean, isRemovable: (File) -> Boolean): List<VolumeCandidate> =
        roots.filter(isReady).map { VolumeCandidate(it.path, it.path.trimEnd('\\', '/'), isRemovable(it)) }

    fun scan(): List<VolumeCandidate> = cancellableCatching("DesktopVolumeScanner scan") {
        when {
            DesktopPlatformPaths.isWindows() -> windows(File.listRoots().toList(), { it.exists() && it.totalSpace > 0 }) { windowsDriveIsRemovable(it) }
            DesktopPlatformPaths.isMacOs() -> mac(
                File("/Volumes").listFiles { f -> f.isDirectory }.orEmpty().map { "/Volumes/" + it.name },
                macHiddenMountPoints(macMountOutput())
            ) { cancellableCatching("DesktopVolumeScanner boot disk alias") { File(it).canonicalPath == "/" }.getOrDefault(false) }
            else -> linux(File("/proc/self/mountinfo").readLines(), System.getProperty("user.name").orEmpty())
        }
    }.getOrDefault(emptyList())

    /** Windows names the drive kind in its type description ("Removable Disk", "USB Drive") for sticks and cards. */
    private fun windowsDriveIsRemovable(root: File): Boolean =
        cancellableCatching("DesktopVolumeScanner drive kind") {
            javax.swing.filechooser.FileSystemView.getFileSystemView().getSystemTypeDescription(root).orEmpty().let {
                it.contains("Removable", ignoreCase = true) || it.contains("USB", ignoreCase = true)
            }
        }.getOrDefault(false)

    private fun unescapeMountPoint(raw: String): String =
        Regex("\\\\([0-7]{3})").replace(raw) { it.groupValues[1].toInt(8).toChar().toString() }
}
