package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCacheToolsTest {
    @Test
    fun sortAndFilterOrdersByLargestCacheThenNameAndDeduplicates() {
        val raw = listOf(
            AppCacheEntry("com.beta", "Beta", 10_000L),
            AppCacheEntry("com.alpha", "Alpha", 10_000L),
            AppCacheEntry("com.big", "Big App", 500_000_000L),
            AppCacheEntry("com.big", "Big App", 100_000L),
            AppCacheEntry("com.tiny", "Tiny", 512L),
        )
        val result = sortAndFilterAppCaches(raw, minBytes = 1024L)
        assertEquals(listOf("com.big", "com.alpha", "com.beta"), result.map { it.packageName })
        assertEquals(500_000_000L, result.first().cacheBytes)
        assertEquals(500_020_000L, totalAppCacheBytes(result))
    }

    @Test
    fun playFlavorNeverExposesShizukuOrAccessibilityClearActions() {
        val playState = AppCacheState(
            supported = true,
            usageAccessGranted = true,
            entries = listOf(AppCacheEntry("com.example", "Example", 40_000_000L)),
            canClearAllSystem = true,
            automationEligible = false,
            shizukuReady = true,
            accessibilityReady = true,
        )
        val actions = availableClearActions(playState)
        assertTrue(AppCacheClearAction.SYSTEM_CLEAR_ALL in actions)
        assertTrue(AppCacheClearAction.OPEN_APP_INFO in actions)
        assertFalse(AppCacheClearAction.SHIZUKU_CLEAR_ALL in actions)
        assertFalse(AppCacheClearAction.ACCESSIBILITY_CLEAR_SELECTED in actions)
    }

    @Test
    fun systemClearAllIsHiddenUntilUsageAccessGrantedAndCacheExists() {
        val noUsage = AppCacheState(
            supported = true,
            usageAccessGranted = false,
            entries = listOf(AppCacheEntry("com.example", "Example", 0L)),
            canClearAllSystem = true,
        )
        assertFalse(AppCacheClearAction.SYSTEM_CLEAR_ALL in availableClearActions(noUsage))

        val emptyCache = noUsage.copy(usageAccessGranted = true, entries = emptyList())
        assertFalse(AppCacheClearAction.SYSTEM_CLEAR_ALL in availableClearActions(emptyCache))

        val ready = noUsage.copy(
            usageAccessGranted = true,
            entries = listOf(AppCacheEntry("com.example", "Example", 10_000_000L)),
        )
        assertTrue(AppCacheClearAction.SYSTEM_CLEAR_ALL in availableClearActions(ready))
    }

    @Test
    fun nonPlayFlavorExposesShizukuAndAccessibilityWhenReady() {
        val githubState = AppCacheState(
            supported = true,
            usageAccessGranted = true,
            entries = listOf(AppCacheEntry("com.example", "Example", 40_000_000L)),
            canClearAllSystem = false,
            automationEligible = true,
            shizukuReady = true,
            accessibilityReady = true,
        )
        val actions = availableClearActions(githubState)
        assertFalse(AppCacheClearAction.SYSTEM_CLEAR_ALL in actions)
        assertTrue(AppCacheClearAction.OPEN_APP_INFO in actions)
        assertTrue(AppCacheClearAction.SHIZUKU_CLEAR_ALL in actions)
        assertTrue(AppCacheClearAction.ACCESSIBILITY_CLEAR_SELECTED in actions)
    }

    @Test
    fun clearCacheLabelMatchesCacheButtonsAndNeverStorageOrData() {
        assertTrue(AppCacheNodeMatcher.isClearCacheLabel("Clear cache"))
        assertTrue(AppCacheNodeMatcher.isClearCacheLabel("CLEAR CACHE"))
        assertTrue(AppCacheNodeMatcher.isClearCacheLabel("Borrar caché"))
        assertTrue(AppCacheNodeMatcher.isClearCacheLabel("清除缓存"))

        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("Clear storage"))
        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("Clear data"))
        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("Clear all data"))
        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("Borrar almacenamiento"))
        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("清除存储空间"))
        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("Force stop"))
        assertFalse(AppCacheNodeMatcher.isClearCacheLabel("Uninstall"))
    }

    @Test
    fun storageEntryLabelMatchesStorageSubmenuAndNotClearButtons() {
        assertTrue(AppCacheNodeMatcher.isStorageEntryLabel("Storage"))
        assertTrue(AppCacheNodeMatcher.isStorageEntryLabel("Storage & cache"))
        assertTrue(AppCacheNodeMatcher.isStorageEntryLabel("Storage and cache"))
        assertTrue(AppCacheNodeMatcher.isStorageEntryLabel("Storage usage"))
        assertTrue(AppCacheNodeMatcher.isStorageEntryLabel("Almacenamiento y caché"))
        assertTrue(AppCacheNodeMatcher.isStorageEntryLabel("存储和缓存"))

        assertFalse(AppCacheNodeMatcher.isStorageEntryLabel("Clear storage"))
        assertFalse(AppCacheNodeMatcher.isStorageEntryLabel("Notifications"))
        assertFalse(AppCacheNodeMatcher.isStorageEntryLabel("Permissions"))
    }

    @Test
    fun settingsPackageMatcherRecognizesSettingsAndRejectsNormalApps() {
        assertTrue(AppCacheNodeMatcher.isSettingsPackage("com.android.settings"))
        assertTrue(AppCacheNodeMatcher.isSettingsPackage("com.samsung.android.settings"))
        assertTrue(AppCacheNodeMatcher.isSettingsPackage("com.hihonor.settings"))
        assertFalse(AppCacheNodeMatcher.isSettingsPackage("com.fileapex"))
        assertFalse(AppCacheNodeMatcher.isSettingsPackage("com.android.chrome"))
    }

    @Test
    fun desktopStateExposesDirectClearAction() {
        val desktopState = AppCacheState(
            supported = true,
            usageAccessGranted = true,
            entries = listOf(AppCacheEntry("/Users/test/Library/Caches/Firefox", "Firefox", 25_000_000L)),
            canDirectClear = true,
        )
        val actions = availableClearActions(desktopState)
        assertTrue(AppCacheClearAction.DIRECT_CLEAR_SELECTED in actions)
        assertTrue(AppCacheClearAction.OPEN_APP_INFO in actions)
        assertFalse(AppCacheClearAction.SYSTEM_CLEAR_ALL in actions)
        assertFalse(AppCacheClearAction.SHIZUKU_CLEAR_ALL in actions)
    }

    @Test
    fun macOsCacheScanListsAppCachesAndSkipsAppleSystemCaches() {
        val home = Files.createTempDirectory("fa137-mac").toFile()
        try {
            val caches = File(home, "Library/Caches").apply { mkdirs() }
            File(caches, "Firefox/data.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(4096)) }
            File(caches, "com.spotify.client/track.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(8192)) }
            File(caches, "com.apple.Safari/cache.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(16384)) }

            val found = scanDesktopAppCaches(DesktopOs.MACOS, home, emptyMap())
            assertEquals(2, found.size)
            assertEquals(8192L, found[0].cacheBytes)
            assertEquals(4096L, found[1].cacheBytes)
            assertFalse(found.any { it.packageName.contains("com.apple.") })
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun linuxCacheScanRespectsXdgCacheHomeAndClearsSafely() {
        val root = Files.createTempDirectory("fa137-linux").toFile()
        val outside = Files.createTempDirectory("fa137-outside").toFile()
        try {
            val xdg = File(root, "xdg-cache").apply { mkdirs() }
            val appCache = File(xdg, "chromium")
            File(appCache, "entry.dat").apply { parentFile.mkdirs(); writeBytes(ByteArray(2048)) }
            val outsideFile = File(outside, "keep.txt").apply { writeText("do not delete") }

            val found = scanDesktopAppCaches(DesktopOs.LINUX, root, mapOf("XDG_CACHE_HOME" to xdg.absolutePath))
            assertEquals(1, found.size)
            assertEquals("chromium", found.single().appName)
            assertEquals(2048L, found.single().cacheBytes)

            val outcome = clearDesktopCacheDirectories(
                targets = listOf(appCache.absolutePath, outside.absolutePath, xdg.absolutePath),
                allowedRoots = listOf(xdg),
            )
            assertEquals(1, outcome.clearedEntries)
            assertEquals(2048L, outcome.freedBytes)
            assertEquals(0, outcome.skippedFiles)
            assertTrue(outsideFile.exists())
            assertTrue(xdg.exists())
            assertEquals(0, appCache.listFiles().orEmpty().size)
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun windowsCacheScanFindsTempAndAppCacheSubfoldersOnly() {
        val home = Files.createTempDirectory("fa137-win").toFile()
        try {
            val localAppData = File(home, "AppData/Local").apply { mkdirs() }
            File(localAppData, "Temp/a.tmp").apply { parentFile.mkdirs(); writeBytes(ByteArray(1024)) }
            File(localAppData, "Discord/Cache/f_001").apply { parentFile.mkdirs(); writeBytes(ByteArray(3072)) }
            File(localAppData, "Discord/settings.json").apply { parentFile.mkdirs(); writeText("{}") }

            val found = scanDesktopAppCaches(DesktopOs.WINDOWS, home, mapOf("LOCALAPPDATA" to localAppData.absolutePath))
            assertEquals(2, found.size)
            assertEquals(3072L, found[0].cacheBytes)
            assertEquals(1024L, found[1].cacheBytes)
            assertTrue(found[0].packageName.endsWith("Cache"))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun sizeFilterAndLargeSelectionRespectThresholdsAndExclusions() {
        val mb = 1024L * 1024L
        val entries = listOf(
            AppCacheEntry("com.huge", "Huge", 250 * mb),
            AppCacheEntry("com.pinned", "Pinned", 300 * mb),
            AppCacheEntry("com.mid", "Mid", 75 * mb),
            AppCacheEntry("com.small", "Small", 10 * mb),
        )
        val excluded = setOf("com.pinned")

        assertEquals(4, filterAppCacheEntries(entries, AppCacheSizeFilter.ALL).size)
        assertEquals(3, filterAppCacheEntries(entries, AppCacheSizeFilter.OVER_50_MB).size)
        assertEquals(2, filterAppCacheEntries(entries, AppCacheSizeFilter.OVER_100_MB).size)

        assertEquals(setOf("com.huge"), selectLargeAppCaches(entries, excluded))
        assertEquals(setOf("com.huge", "com.mid", "com.small"), selectAllSelectableAppCaches(entries, excluded))
    }

    @Test
    fun computeFreedBytesTracksOnlyTargetsAndNeverGoesNegative() {
        val before = listOf(
            AppCacheEntry("com.a", "A", 100_000L),
            AppCacheEntry("com.b", "B", 50_000L),
            AppCacheEntry("com.other", "Other", 900_000L),
        )
        val after = listOf(
            AppCacheEntry("com.a", "A", 10_000L),
            AppCacheEntry("com.b", "B", 60_000L),
            AppCacheEntry("com.other", "Other", 100_000L),
        )
        assertEquals(90_000L, computeFreedBytes(before, after, setOf("com.a", "com.b")))
    }

    @Test
    fun runningProcessMatcherDetectsOpenDesktopAppsWithoutShortFalsePositives() {
        val running = setOf("firefox", "google chrome", "slack")
        assertTrue(isAppLikelyRunning(AppCacheEntry("/Users/u/Library/Caches/Firefox", "Firefox", 100L), running))
        assertTrue(isAppLikelyRunning(AppCacheEntry("/Users/u/Library/Caches/com.google.Chrome", "Chrome", 100L), running))
        assertFalse(isAppLikelyRunning(AppCacheEntry("/Users/u/Library/Caches/Spotify", "Spotify", 100L), running))
        assertFalse(isAppLikelyRunning(AppCacheEntry("/Users/u/Library/Caches/go", "go", 100L), running))
        // Generic bundle segments like "app" or "utils" must never false-positive as running.
        assertFalse(isAppLikelyRunning(AppCacheEntry("/Users/u/Library/Caches/dev.roughpatch.app", "Rough Patch", 100L), setOf("cursor", "myapp")))
        assertFalse(isAppLikelyRunning(AppCacheEntry("/Users/u/Library/Caches/com.vorssaint.utils", "Vorssaint Utils", 100L), setOf("diskutils", "cursor")))
    }

    @Test
    fun macBundleResolutionMapsInstalledAppsAndKeepsVendorOnFallback() {
        val appsRoot = Files.createTempDirectory("fa137-apps").toFile()
        val home = Files.createTempDirectory("fa137-mac-names").toFile()
        try {
            fun addApp(dirName: String, bundleId: String, displayName: String) {
                val plist = File(appsRoot, "$dirName/Contents/Info.plist")
                plist.parentFile.mkdirs()
                plist.writeText(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <plist version="1.0"><dict>
                        <key>CFBundleIdentifier</key><string>$bundleId</string>
                        <key>CFBundleDisplayName</key><string>$displayName</string>
                    </dict></plist>
                    """.trimIndent()
                )
            }
            addApp("Cursor.app", "com.todesktop.230313mzl4w4u92", "Cursor")
            addApp("Rough Patch.app", "dev.roughpatch.app", "Rough Patch")
            addApp("Vorssaint Utils.app", "com.vorssaint.utils", "Vorssaint Utils")

            val caches = File(home, "Library/Caches").apply { mkdirs() }
            File(caches, "com.todesktop.230313mzl4w4u92/a.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(5000)) }
            File(caches, "com.todesktop.230313mzl4w4u92.ShipIt/b.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(4000)) }
            File(caches, "dev.roughpatch.app/c.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(3000)) }
            File(caches, "com.vorssaint.utils/d.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(2000)) }
            File(caches, "com.meta.endo/e.bin").apply { parentFile.mkdirs(); writeBytes(ByteArray(1000)) }

            val bundleNames = scanMacInstalledBundleNames(listOf(appsRoot))
            val found = scanDesktopAppCaches(DesktopOs.MACOS, home, emptyMap(), bundleNames = bundleNames)
            assertEquals(
                listOf("Cursor", "Cursor (Updater)", "Rough Patch", "Vorssaint Utils", "Meta Endo"),
                found.map { it.appName }
            )
        } finally {
            appsRoot.deleteRecursively()
            home.deleteRecursively()
        }
    }
}
