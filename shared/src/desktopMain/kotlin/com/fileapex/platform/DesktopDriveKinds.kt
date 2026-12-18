package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** What the system says about a drive; [isRemovable] is null when it said nothing and the scanner's own guess stands. */
internal data class DriveDetails(val kind: DriveKind, val isRemovable: Boolean?)

/** Reads the kind of each drive once, off the caller's thread, and remembers it for as long as the drive stays mounted. */
internal class DriveKindCache(
    private val executor: ExecutorService,
    private val waitMillis: Long,
    private val resolve: (List<VolumeCandidate>) -> Map<String, DriveDetails>
) {
    private val known = ConcurrentHashMap<String, DriveDetails>()
    private val asked = ConcurrentHashMap.newKeySet<String>()

    /** Answers from memory; a drive not seen before is looked up and waited for at most [waitMillis], then finishes in the background. */
    fun detailsOf(candidates: List<VolumeCandidate>): Map<String, DriveDetails> {
        val present = candidates.map { it.path }.toSet()
        asked.retainAll(present)
        known.keys.retainAll(present)
        val fresh = candidates.filter { asked.add(it.path) }
        if (fresh.isNotEmpty()) {
            val job = executor.submit {
                cancellableCatching("DriveKindCache lookup") { known.putAll(resolve(fresh)) }
            }
            try {
                job.get(waitMillis, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                Unit
            }
        }
        return known.filterKeys { it in present }
    }
}

/** Parsers take the system's own output as arguments so they run on any machine; [detailsOf] picks the one for this OS. */
internal object DesktopDriveKinds {
    private val cache = DriveKindCache(
        Executors.newSingleThreadExecutor { Thread(it, "drive-kinds").apply { isDaemon = true } },
        waitMillis = 1500,
        resolve = ::resolveHere
    )

    fun detailsOf(candidates: List<VolumeCandidate>): Map<String, DriveDetails> = cache.detailsOf(candidates)

    fun mac(diskutilInfo: String): DriveDetails {
        fun field(name: String) = Regex("^\\s*$name:\\s*(.+)$", RegexOption.MULTILINE).find(diskutilInfo)?.groupValues?.get(1)?.trim()
        val protocol = field("Protocol").orEmpty()
        val solid = field("Solid State")
        val kind = when {
            protocol.contains("Apple Fabric", true) || protocol.contains("PCI", true) || protocol.contains("NVM", true) -> DriveKind.Nvme
            solid.equals("Yes", true) -> DriveKind.Ssd
            solid.equals("No", true) -> DriveKind.Hdd
            else -> DriveKind.Unknown
        }
        val removable = when (field("Device Location")?.lowercase()) {
            "internal" -> false
            "external" -> true
            else -> null
        }
        return DriveDetails(kind, removable)
    }

    fun linuxParentDisk(device: String): String? {
        if (!device.startsWith("/dev/")) return null
        val name = device.removePrefix("/dev/")
        return Regex("^((?:nvme\\d+n\\d+|mmcblk\\d+|loop\\d+))p\\d+$").find(name)?.groupValues?.get(1)
            ?: Regex("^([a-z]+)\\d+$").find(name)?.groupValues?.get(1)
            ?: name.takeIf { it.isNotEmpty() && '/' !in it }
    }

    fun linux(disk: String, rotational: String?): DriveDetails = DriveDetails(
        when {
            disk.startsWith("nvme") -> DriveKind.Nvme
            rotational?.trim() == "0" -> DriveKind.Ssd
            rotational?.trim() == "1" -> DriveKind.Hdd
            else -> DriveKind.Unknown
        },
        null
    )

    /** Lines are `letter|MediaType|BusType` as printed by [WINDOWS_SCRIPT]; the key is the drive as `C:`. */
    fun windows(lines: List<String>): Map<String, DriveDetails> = lines.mapNotNull { line ->
        val parts = line.trim().split('|')
        if (parts.size != 3 || parts[0].length != 1) return@mapNotNull null
        val bus = parts[2]
        val kind = when {
            bus.equals("NVMe", true) -> DriveKind.Nvme
            parts[1].equals("SSD", true) -> DriveKind.Ssd
            parts[1].equals("HDD", true) -> DriveKind.Hdd
            else -> DriveKind.Unknown
        }
        (parts[0].uppercase() + ":") to DriveDetails(kind, if (bus.equals("USB", true)) true else null)
    }.toMap()

    const val WINDOWS_SCRIPT = "Get-Partition | Where-Object { \$_.DriveLetter } | ForEach-Object { " +
        "\$d = Get-PhysicalDisk -DeviceNumber \$_.DiskNumber -ErrorAction SilentlyContinue; " +
        "\"\$(\$_.DriveLetter)|\$(\$d.MediaType)|\$(\$d.BusType)\" }"

    private fun resolveHere(candidates: List<VolumeCandidate>): Map<String, DriveDetails> = when {
        DesktopPlatformPaths.isWindows() -> {
            val byLetter = windowsLines().let(::windows)
            candidates.mapNotNull { c -> byLetter[c.path.take(2).uppercase()]?.let { c.path to it } }.toMap()
        }
        DesktopPlatformPaths.isMacOs() -> candidates.associate { it.path to mac(run(listOf("/usr/sbin/diskutil", "info", it.path)).joinToString("\n")) }
        else -> candidates.mapNotNull { c ->
            val disk = c.device?.let(::linuxParentDisk) ?: return@mapNotNull null
            c.path to linux(disk, cancellableCatching("DesktopDriveKinds rotational") { File("/sys/block/$disk/queue/rotational").readText() }.getOrNull())
        }.toMap()
    }

    private fun windowsLines(): List<String> =
        run(listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", WINDOWS_SCRIPT))

    private fun run(command: List<String>): List<String> = cancellableCatching("DesktopDriveKinds command") {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        try {
            val lines = process.inputStream.bufferedReader().readLines()
            if (!process.waitFor(20, TimeUnit.SECONDS)) emptyList() else lines
        } finally {
            process.destroyForcibly()
        }
    }.getOrDefault(emptyList())
}
