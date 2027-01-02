package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.fileapex.util.cancellableCatching
import java.io.File
import java.nio.file.Files

internal enum class DesktopOs { MACOS, WINDOWS, LINUX }

private val macSkippedPrefixes = listOf(
    "com.apple.",
    "CloudKit",
    "FamilyCircle",
    "GeoServices",
    "PassKit",
)

private val windowsSkippedApps = setOf(
    "microsoft",
    "packages",
    "temp",
    "programs",
    "connecteddevicesplatform",
    "d3dscache",
    "elevateddiagnostics",
    "placeholdertilelogofolder",
    "publishers",
    "comms",
)

private val windowsCacheSubpaths = listOf(
    "Cache",
    "Code Cache",
    "GPUCache",
    "cache2",
    "User Data/Default/Cache",
    "User Data/Default/Code Cache",
    "User Data/Default/GPUCache",
)

actual fun appCacheToolsSupported(): Boolean = true

actual fun queryAppCaches(): AppCacheState {
    val os = detectDesktopOs()
    val home = File(System.getProperty("user.home").orEmpty())
    val running = currentRunningProcessNames()
    val bundleNames = if (os == DesktopOs.MACOS) {
        scanMacInstalledBundleNames(
            listOf(File("/Applications"), File(home, "Applications"), File("/System/Applications"))
        )
    } else {
        emptyMap()
    }
    val entries = scanDesktopAppCaches(os, home, System.getenv(), running, bundleNames)
    return AppCacheState(
        supported = true,
        usageAccessGranted = true,
        entries = entries,
        canClearAllSystem = false,
        canDirectClear = true,
        automationEligible = false,
    )
}

actual fun loadAppCacheIcon(packageName: String): ImageBitmap? = null

actual fun openUsageAccessSettings() = Unit

actual fun openAppStorageSettings(packageName: String) {
    if (packageName.isBlank()) return
    openLocalFile(packageName)
}

actual fun launchSystemClearAppCache(): Boolean = false

actual fun clearAppCachesDirectly(targets: List<String>): DirectClearOutcome {
    if (targets.isEmpty()) return DirectClearOutcome(0, 0L, 0)
    val os = detectDesktopOs()
    val home = File(System.getProperty("user.home").orEmpty())
    val roots = desktopCacheRoots(os, home, System.getenv())
    val outcome = clearDesktopCacheDirectories(targets, roots)
    if (outcome.clearedEntries > 0 || outcome.freedBytes > 0L) {
        StorageToolsEvents.changed.tryEmit(Unit)
    }
    return outcome
}

actual fun clearAppCachesViaShizuku(packageNames: List<String>): Int = 0

actual fun startAccessibilityCacheClear(entries: List<AppCacheEntry>): Boolean = false

actual fun stopAccessibilityCacheClear() = Unit

actual fun openShizukuForAppCache() = Unit

actual fun openAccessibilityForAppCache() = Unit

internal fun detectDesktopOs(osName: String = System.getProperty("os.name").orEmpty()): DesktopOs {
    val lower = osName.lowercase()
    return when {
        "mac" in lower || "darwin" in lower -> DesktopOs.MACOS
        "win" in lower -> DesktopOs.WINDOWS
        else -> DesktopOs.LINUX
    }
}

internal fun desktopCacheRoots(os: DesktopOs, userHome: File, env: Map<String, String>): List<File> = when (os) {
    DesktopOs.MACOS -> listOf(File(userHome, "Library/Caches"))
    DesktopOs.LINUX -> {
        val xdg = env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() }?.let(::File)
        listOf(xdg ?: File(userHome, ".cache"))
    }
    DesktopOs.WINDOWS -> {
        val local = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(userHome, "AppData/Local")
        listOf(local)
    }
}

internal fun scanDesktopAppCaches(
    os: DesktopOs,
    userHome: File,
    env: Map<String, String>,
    runningProcesses: Set<String> = emptySet(),
    bundleNames: Map<String, String> = emptyMap(),
): List<AppCacheEntry> {
    val found = ArrayList<AppCacheEntry>()
    when (os) {
        DesktopOs.MACOS -> {
            val root = desktopCacheRoots(os, userHome, env).first()
            for (child in root.listFiles().orEmpty()) {
                if (!isRegularDirectory(child) || child.name.startsWith(".")) continue
                if (macSkippedPrefixes.any { child.name.startsWith(it, ignoreCase = true) }) continue
                val bytes = directorySizeBytes(child)
                if (bytes > 0L) {
                    found += AppCacheEntry(
                        packageName = child.absolutePath,
                        appName = resolveMacCacheDisplayName(child.name, bundleNames),
                        cacheBytes = bytes,
                    )
                }
            }
        }
        DesktopOs.LINUX -> {
            val root = desktopCacheRoots(os, userHome, env).first()
            for (child in root.listFiles().orEmpty()) {
                if (!isRegularDirectory(child) || child.name.startsWith(".")) continue
                val bytes = directorySizeBytes(child)
                if (bytes > 0L) {
                    found += AppCacheEntry(
                        packageName = child.absolutePath,
                        appName = child.name,
                        cacheBytes = bytes,
                    )
                }
            }
        }
        DesktopOs.WINDOWS -> {
            val local = desktopCacheRoots(os, userHome, env).first()
            val temp = File(local, "Temp")
            if (isRegularDirectory(temp)) {
                val bytes = directorySizeBytes(temp)
                if (bytes > 0L) {
                    found += AppCacheEntry(temp.absolutePath, "Windows Temp", bytes)
                }
            }
            for (appDir in local.listFiles().orEmpty()) {
                if (!isRegularDirectory(appDir) || appDir.name.startsWith(".")) continue
                if (appDir.name.lowercase() in windowsSkippedApps) continue
                for (sub in windowsCacheSubpaths) {
                    val cacheDir = File(appDir, sub)
                    if (!isRegularDirectory(cacheDir)) continue
                    val bytes = directorySizeBytes(cacheDir)
                    if (bytes > 0L) {
                        val label = "${appDir.name} (${cacheDir.name})"
                        found += AppCacheEntry(cacheDir.absolutePath, label, bytes)
                    }
                }
            }
        }
    }
    val tagged = found.map { entry ->
        if (runningProcesses.isEmpty()) entry
        else entry.copy(isRunning = isAppLikelyRunning(entry, runningProcesses))
    }
    return sortAndFilterAppCaches(tagged, minBytes = 1L)
}

/**
 * Deletes only the contents of each target directory after verifying its canonical path is
 * strictly inside one of [allowedRoots], never following symlinks and skipping locked files.
 */
internal fun clearDesktopCacheDirectories(
    targets: List<String>,
    allowedRoots: List<File>,
): DirectClearOutcome {
    val canonicalRoots = allowedRoots.mapNotNull { root ->
        cancellableCatching("AppCacheTools canonicalRoot") { root.canonicalPath }.getOrNull()
    }
    if (canonicalRoots.isEmpty()) return DirectClearOutcome(0, 0L, 0)

    var cleared = 0
    var freedBytes = 0L
    var skippedFiles = 0
    for (raw in targets) {
        val dir = File(raw)
        if (!isRegularDirectory(dir)) continue
        val canonical = cancellableCatching("AppCacheTools canonicalTarget") { dir.canonicalPath }.getOrNull() ?: continue
        val insideAllowed = canonicalRoots.any { root ->
            canonical != root && canonical.startsWith(root + File.separator)
        }
        if (!insideAllowed) continue
        val stats = clearDirectoryContents(dir)
        if (stats.removedAny) cleared++
        freedBytes += stats.freedBytes
        skippedFiles += stats.skippedFiles
    }
    return DirectClearOutcome(cleared, freedBytes, skippedFiles)
}

private data class ClearStats(val removedAny: Boolean, val freedBytes: Long, val skippedFiles: Int)

private fun currentRunningProcessNames(): Set<String> = cancellableCatching("AppCacheTools runningProcesses") {
    val out = HashSet<String>()
    ProcessHandle.allProcesses().use { stream ->
        stream.forEach { handle ->
            val cmd = handle.info().command().orElse(null) ?: return@forEach
            val base = File(cmd).name.removeSuffix(".exe").trim().lowercase()
            if (base.length >= 3) out += base
        }
    }
    out
}.getOrDefault(emptySet())

private fun isRegularDirectory(file: File): Boolean =
    file.isDirectory && !Files.isSymbolicLink(file.toPath())

private fun directorySizeBytes(root: File): Long {
    var total = 0L
    val stack = ArrayDeque<File>()
    stack.addLast(root)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        val children = current.listFiles() ?: continue
        for (child in children) {
            if (Files.isSymbolicLink(child.toPath())) continue
            if (child.isDirectory) stack.addLast(child)
            else if (child.isFile) total += child.length()
        }
    }
    return total
}

private fun clearDirectoryContents(dir: File): ClearStats {
    var removedAny = false
    var freed = 0L
    var skipped = 0
    val children = dir.listFiles() ?: return ClearStats(false, 0L, 0)
    for (child in children) {
        val s = deleteTreeSafely(child)
        if (s.removedAny) removedAny = true
        freed += s.freedBytes
        skipped += s.skippedFiles
    }
    return ClearStats(removedAny, freed, skipped)
}

private fun deleteTreeSafely(file: File): ClearStats {
    if (Files.isSymbolicLink(file.toPath())) {
        val ok = cancellableCatching("AppCacheTools deleteSymlink") { file.delete() }.getOrDefault(false)
        return ClearStats(ok, 0L, if (ok) 0 else 1)
    }
    if (file.isDirectory) {
        var removedAny = false
        var freed = 0L
        var skipped = 0
        for (child in file.listFiles().orEmpty()) {
            val s = deleteTreeSafely(child)
            if (s.removedAny) removedAny = true
            freed += s.freedBytes
            skipped += s.skippedFiles
        }
        val dirRemoved = cancellableCatching("AppCacheTools deleteDir") { file.delete() }.getOrDefault(false)
        return ClearStats(removedAny || dirRemoved, freed, skipped)
    }
    val size = if (file.isFile) file.length() else 0L
    val deleted = cancellableCatching("AppCacheTools delete") { file.delete() }.getOrDefault(false)
    return if (deleted) ClearStats(true, size, 0) else ClearStats(false, 0L, 1)
}

private val reverseDnsTlds = setOf("com", "dev", "org", "net", "io", "app", "co", "me", "ai", "gg", "tv")

internal fun scanMacInstalledBundleNames(appRoots: List<File>): Map<String, String> {
    val map = HashMap<String, String>()
    for (root in appRoots) {
        if (!root.isDirectory) continue
        val candidates = ArrayList<File>()
        for (child in root.listFiles().orEmpty()) {
            if (!child.isDirectory) continue
            if (child.name.endsWith(".app", ignoreCase = true)) {
                candidates += child
            } else {
                // One level deeper for folders like /Applications/Utilities
                child.listFiles().orEmpty()
                    .filter { it.isDirectory && it.name.endsWith(".app", ignoreCase = true) }
                    .forEach { candidates += it }
            }
        }
        for (appBundle in candidates) {
            val plist = File(appBundle, "Contents/Info.plist")
            if (!plist.isFile) continue
            val xml = readPlistAsXml(plist) ?: continue
            val bundleId = extractPlistString(xml, "CFBundleIdentifier")?.trim()?.lowercase() ?: continue
            val display = extractPlistString(xml, "CFBundleDisplayName")?.takeIf { it.isNotBlank() }
                ?: extractPlistString(xml, "CFBundleName")?.takeIf { it.isNotBlank() }
                ?: appBundle.name.removeSuffix(".app")
            map.putIfAbsent(bundleId, display)
        }
    }
    return map
}

private fun readPlistAsXml(plist: File): String? = cancellableCatching("AppCacheTools readPlist") {
    val bytes = plist.readBytes()
    val isBinary = bytes.size >= 6 &&
        bytes[0] == 'b'.code.toByte() &&
        bytes[1] == 'p'.code.toByte() &&
        bytes[2] == 'l'.code.toByte() &&
        bytes[3] == 'i'.code.toByte() &&
        bytes[4] == 's'.code.toByte() &&
        bytes[5] == 't'.code.toByte()
    if (!isBinary) return@cancellableCatching bytes.decodeToString()
    val proc = ProcessBuilder("/usr/bin/plutil", "-convert", "xml1", "-o", "-", plist.absolutePath)
        .redirectErrorStream(true)
        .start()
    val out = proc.inputStream.bufferedReader().readText()
    if (proc.waitFor() == 0) out else null
}.getOrNull()

private fun extractPlistString(xml: String, key: String): String? {
    val regex = Regex("<key>${Regex.escape(key)}</key>\\s*<string>([^<]+)</string>")
    return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
}

internal fun resolveMacCacheDisplayName(folderName: String, bundleNames: Map<String, String>): String {
    val lower = folderName.lowercase()
    bundleNames[lower]?.let { return it }

    if (lower.endsWith(".shipit")) {
        val base = folderName.dropLast(".shipit".length)
        val baseName = bundleNames[base.lowercase()] ?: fallbackBundleName(base)
        return "$baseName (Updater)"
    }

    val prefixMatch = bundleNames.entries
        .filter { (id, _) -> lower.startsWith("$id.") }
        .maxByOrNull { it.key.length }
    if (prefixMatch != null) {
        val suffix = folderName.substring(prefixMatch.key.length + 1)
        return "${prefixMatch.value} ($suffix)"
    }

    return fallbackBundleName(folderName)
}

private fun fallbackBundleName(folderName: String): String {
    val parts = folderName.split('.').filter { it.isNotBlank() }
    if (parts.size >= 2 && parts[0].lowercase() in reverseDnsTlds) {
        return parts.drop(1).joinToString(" ") { segment ->
            segment.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }
    return folderName
}
