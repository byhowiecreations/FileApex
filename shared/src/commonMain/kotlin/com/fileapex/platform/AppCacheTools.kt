package com.fileapex.platform

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

data class AppCacheEntry(
    val packageName: String,
    val appName: String,
    val cacheBytes: Long,
    val isRunning: Boolean = false,
)

data class AppCacheState(
    val supported: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val entries: List<AppCacheEntry> = emptyList(),
    val canClearAllSystem: Boolean = false,
    val canDirectClear: Boolean = false,
    val automationEligible: Boolean = false,
    val shizukuReady: Boolean = false,
    val accessibilityReady: Boolean = false,
)

data class AppCacheAutoProgress(
    val currentIndex: Int,
    val total: Int,
    val currentAppName: String,
)

data class DirectClearOutcome(
    val clearedEntries: Int,
    val freedBytes: Long,
    val skippedFiles: Int,
)

data class AppCacheClearResult(
    val requestedCount: Int,
    val clearedCount: Int,
    val freedBytes: Long,
    val skippedFiles: Int = 0,
    val skippedEntries: List<AppCacheEntry> = emptyList(),
)

enum class AppCacheSizeFilter(val minBytes: Long, val labelKey: String) {
    ALL(0L, "storage_app_caches_filter_all"),
    OVER_50_MB(50L * 1024L * 1024L, "storage_app_caches_filter_50m"),
    OVER_100_MB(100L * 1024L * 1024L, "storage_app_caches_filter_100m"),
}

enum class AppCacheClearAction {
    SYSTEM_CLEAR_ALL,
    DIRECT_CLEAR_SELECTED,
    SHIZUKU_CLEAR_ALL,
    ACCESSIBILITY_CLEAR_SELECTED,
    OPEN_APP_INFO,
}

object AppCacheEvents {
    val progress = MutableStateFlow<AppCacheAutoProgress?>(null)
    val lastResult = MutableStateFlow<AppCacheClearResult?>(null)
    val resumed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}

fun sortAndFilterAppCaches(
    entries: List<AppCacheEntry>,
    minBytes: Long = 0L,
): List<AppCacheEntry> {
    val deduped = LinkedHashMap<String, AppCacheEntry>()
    for (entry in entries) {
        val existing = deduped[entry.packageName]
        if (existing == null || entry.cacheBytes > existing.cacheBytes) {
            deduped[entry.packageName] = entry
        }
    }
    return deduped.values
        .filter { it.cacheBytes >= minBytes }
        .sortedWith(compareByDescending<AppCacheEntry> { it.cacheBytes }.thenBy { it.appName.lowercase() })
}

fun totalAppCacheBytes(entries: List<AppCacheEntry>): Long = entries.sumOf { it.cacheBytes.coerceAtLeast(0L) }

fun filterAppCacheEntries(
    entries: List<AppCacheEntry>,
    filter: AppCacheSizeFilter,
): List<AppCacheEntry> = if (filter.minBytes <= 0L) entries else entries.filter { it.cacheBytes >= filter.minBytes }

fun selectLargeAppCaches(
    entries: List<AppCacheEntry>,
    excluded: Set<String>,
    thresholdBytes: Long = AppCacheSizeFilter.OVER_100_MB.minBytes,
): Set<String> = entries
    .filter { it.packageName !in excluded && it.cacheBytes >= thresholdBytes }
    .map { it.packageName }
    .toSet()

fun selectAllSelectableAppCaches(
    entries: List<AppCacheEntry>,
    excluded: Set<String>,
): Set<String> = entries
    .filter { it.packageName !in excluded }
    .map { it.packageName }
    .toSet()

fun computeFreedBytes(
    before: List<AppCacheEntry>,
    after: List<AppCacheEntry>,
    targetPackages: Set<String>,
): Long {
    val afterMap = after.associateBy { it.packageName }
    var freed = 0L
    for (entry in before) {
        if (entry.packageName !in targetPackages) continue
        val now = afterMap[entry.packageName]?.cacheBytes ?: 0L
        freed += (entry.cacheBytes - now).coerceAtLeast(0L)
    }
    return freed
}

private val genericProcessTokens = setOf(
    "app", "apps", "utils", "util", "helper", "helpers", "client", "cache", "caches",
    "temp", "updater", "shipit", "desktop", "service", "agent", "daemon", "manager",
    "launcher", "viewer", "player", "data", "main", "core", "host", "node", "cli",
)

fun isAppLikelyRunning(entry: AppCacheEntry, runningProcessNames: Set<String>): Boolean {
    if (runningProcessNames.isEmpty()) return false
    val cleanName = entry.appName.substringBefore(" (").trim().lowercase()
    val collapsedName = cleanName.replace(" ", "")
    val candidates = buildSet {
        if (cleanName.length >= 3 && cleanName !in genericProcessTokens) add(cleanName)
        if (collapsedName.length >= 3 && collapsedName !in genericProcessTokens) add(collapsedName)
        val leaf = entry.packageName.substringAfterLast('/').substringAfterLast('\\').lowercase()
        if ('.' !in leaf && leaf.length >= 3 && leaf !in genericProcessTokens) add(leaf)
    }
    if (candidates.isEmpty()) return false
    return runningProcessNames.any { proc ->
        val p = proc.lowercase().removeSuffix(".exe").trim()
        val pCollapsed = p.replace(" ", "")
        p.length >= 3 && candidates.any { c ->
            p == c || pCollapsed == c ||
                (c.length >= 5 && (p.startsWith("$c ") || p.endsWith(" $c")))
        }
    }
}

fun availableClearActions(state: AppCacheState): Set<AppCacheClearAction> {
    if (!state.supported) return emptySet()
    val actions = LinkedHashSet<AppCacheClearAction>()
    if (state.canClearAllSystem && state.usageAccessGranted && state.entries.any { it.cacheBytes > 0L }) {
        actions += AppCacheClearAction.SYSTEM_CLEAR_ALL
    }
    if (state.canDirectClear) actions += AppCacheClearAction.DIRECT_CLEAR_SELECTED
    actions += AppCacheClearAction.OPEN_APP_INFO
    if (state.automationEligible) {
        if (state.shizukuReady) actions += AppCacheClearAction.SHIZUKU_CLEAR_ALL
        if (state.accessibilityReady) actions += AppCacheClearAction.ACCESSIBILITY_CLEAR_SELECTED
    }
    return actions
}

/**
 * Pure label/package matchers used by the optional GitHub/F-Droid accessibility helper so it taps
 * only "Clear cache" and never "Clear storage" or "Clear data".
 */
object AppCacheNodeMatcher {
    private val clearCacheExact = setOf(
        "clear cache",
        "borrar caché",
        "borrar cache",
        "vaciar caché",
        "vaciar cache",
        "清除缓存",
        "清空缓存",
    )

    private val dangerWords = listOf(
        "storage",
        "data",
        "almacenamiento",
        "datos",
        "存储",
        "数据",
        "uninstall",
        "force stop",
    )

    private val storageEntryHints = listOf(
        "storage",
        "almacenamiento",
        "存储",
    )

    private val clearActionPrefixes = listOf(
        "clear ",
        "delete ",
        "borrar ",
        "vaciar ",
        "清除",
        "清空",
    )

    private val settingsPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.miui.securitycenter",
        "com.hihonor.settings",
        "com.huawei.systemmanager",
        "com.oplus.settings",
        "com.coloros.settings",
    )

    fun isClearCacheLabel(raw: String?): Boolean {
        val text = raw?.trim()?.lowercase()?.replace(Regex("\\s+"), " ") ?: return false
        if (text.isEmpty()) return false
        if (dangerWords.any { text.contains(it) }) return false
        if (text in clearCacheExact) return true
        return (text.contains("clear") && text.contains("cache")) ||
            (text.contains("borrar") && (text.contains("caché") || text.contains("cache"))) ||
            (text.contains("清除") && text.contains("缓存"))
    }

    fun isStorageEntryLabel(raw: String?): Boolean {
        val text = raw?.trim()?.lowercase()?.replace(Regex("\\s+"), " ") ?: return false
        if (text.isEmpty()) return false
        if (clearActionPrefixes.any { text.startsWith(it) }) return false
        return storageEntryHints.any { text.contains(it) }
    }

    fun isSettingsPackage(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.lowercase() ?: return false
        if (pkg in settingsPackages) return true
        return pkg.endsWith(".settings") || pkg.contains(".settings.")
    }
}

expect fun appCacheToolsSupported(): Boolean

expect fun queryAppCaches(): AppCacheState

expect fun loadAppCacheIcon(packageName: String): ImageBitmap?

expect fun openUsageAccessSettings()

expect fun openAppStorageSettings(packageName: String)

/** Launches Android's system dialog (API 30+) to clear app caches. Returns true if launched. */
expect fun launchSystemClearAppCache(): Boolean

/** Clears selected user cache folders directly on desktop platforms. */
expect fun clearAppCachesDirectly(targets: List<String>): DirectClearOutcome

/** Clears cache for [packageNames] via Shizuku on non-Play builds. Returns number of apps cleared. */
expect fun clearAppCachesViaShizuku(packageNames: List<String>): Int

/** Starts accessibility-assisted cache clearing on non-Play builds. Returns true if started. */
expect fun startAccessibilityCacheClear(entries: List<AppCacheEntry>): Boolean

expect fun stopAccessibilityCacheClear()

expect fun openShizukuForAppCache()

expect fun openAccessibilityForAppCache()
